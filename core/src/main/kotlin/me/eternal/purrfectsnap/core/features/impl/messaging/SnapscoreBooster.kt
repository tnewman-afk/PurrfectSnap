package me.eternal.purrfectsnap.core.features.impl.messaging

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import me.eternal.purrfectsnap.common.data.ContentType
import me.eternal.purrfectsnap.common.data.MessagingRuleType
import me.eternal.purrfectsnap.core.event.events.impl.SendMessageWithContentEvent
import me.eternal.purrfectsnap.core.features.Feature
import me.eternal.purrfectsnap.core.util.CallbackBuilder
import me.eternal.purrfectsnap.core.wrapper.AbstractWrapper
import me.eternal.purrfectsnap.core.wrapper.impl.MessageContent
import me.eternal.purrfectsnap.core.wrapper.impl.MessageDestinations
import me.eternal.purrfectsnap.core.wrapper.impl.SnapUUID
import me.eternal.purrfectsnap.mapper.impl.CallbackMapper
import java.util.Collections
import java.util.IdentityHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToLong

class SnapscoreBooster : Feature("Snapscore Booster") {
    companion object {
        private const val SEND_TIMEOUT_MS = 15_000L
        private const val MIN_INTERVAL_MS = 500L
    }

    private val config by lazy { context.config.messaging.snapscoreBooster }
    private val sendMutex = Mutex()
    private val internalSendDepth = AtomicInteger(0)

    private val sendMessageCallbackClass by lazy {
        lateinit var result: Class<*>
        context.mappings.useMapper(CallbackMapper::class) {
            result = callbacks.getClass("SendMessageCallback") ?: error("Failed to resolve SendMessageCallback")
        }
        result
    }

    private val sendMessageWithContentMethod by lazy {
        sequence {
            var current: Class<*>? = context.classCache.conversationManager
            while (current != null && current != Any::class.java && current != Object::class.java) {
                yield(current)
                current = current.superclass
            }
        }.flatMap { it.declaredMethods.asSequence() }
            .first { it.name == "sendMessageWithContent" }
    }

    override fun init() {
        context.event.subscribe(SendMessageWithContentEvent::class) { event ->
            if (internalSendDepth.get() > 0) return@subscribe
            if (config.globalState != true || event.canceled) return@subscribe

            val contentType = event.messageContent.contentType
            if (contentType != ContentType.SNAP && contentType != ContentType.EXTERNAL_MEDIA) return@subscribe

            val originalConversationIds = event.destinations.conversations
                ?.map { it.toString() }
                ?.filter { it.isNotBlank() }
                ?.toSet()
                ?: emptySet()
            if (originalConversationIds.isEmpty()) return@subscribe

            val originalMessageJson = runCatching {
                context.gson.toJson(event.messageContent.instanceNonNull())
            }.getOrElse {
                context.log.error("Snapscore Booster failed to capture the outgoing snap template", it)
                return@subscribe
            }

            event.addCallbackResult("onSuccess") {
                context.coroutineScope.launch {
                    dispatchBoost(originalMessageJson, originalConversationIds)
                }
            }
        }
    }

    private suspend fun dispatchBoost(
        originalMessageJson: String,
        originalConversationIds: Set<String>
    ) {
        if (config.globalState != true) return

        sendMutex.withLock {
            val targetConversationIds = resolveTargetConversationIds()
                .filterNot { it in originalConversationIds }
                .distinct()

            if (targetConversationIds.isEmpty()) {
                return@withLock
            }

            val intervalMs = (60_000.0 / config.snapsPerMinute.get().coerceAtLeast(1))
                .roundToLong()
                .coerceAtLeast(MIN_INTERVAL_MS)

            targetConversationIds.forEachIndexed { index, conversationId ->
                if (config.globalState != true) {
                    return@withLock
                }

                val success = sendBoosterSnap(conversationId, originalMessageJson)
                if (!success) {
                    context.log.warn("Snapscore Booster failed to send to $conversationId")
                }

                if (index < targetConversationIds.lastIndex) {
                    delay(intervalMs)
                }
            }
        }
    }

    private fun resolveTargetConversationIds(): List<String> {
        return context.bridgeClient.getRuleIds(MessagingRuleType.AUTO_SEND_SNAPS)
            .mapNotNull { targetId ->
                val dmConversationId = context.database.getDMConversationId(targetId)
                when {
                    targetId.isBlank() -> null
                    dmConversationId != null -> dmConversationId
                    context.database.getFriendInfo(targetId) != null -> null
                    else -> targetId
                }
            }
    }

    private suspend fun sendBoosterSnap(
        conversationId: String,
        originalMessageJson: String
    ): Boolean {
        val conversationManager = context.feature(Messaging::class).conversationManager?.instanceNonNull()
            ?: return false
        val completion = CompletableDeferred<Boolean>()

        val callback = CallbackBuilder(sendMessageCallbackClass)
            .override("onSuccess") {
                completion.complete(true)
            }
            .override("onError", shouldUnhook = false) {
                completion.complete(false)
            }
            .build()

        val messageContent = createMessageContentFromOriginal(originalMessageJson)
        val destinations = MessageDestinations(
            AbstractWrapper.newEmptyInstance(context.classCache.messageDestinations)
        ).apply {
            conversations = arrayListOf(SnapUUID(conversationId))
            stories = arrayListOf()
            mPhoneNumbers = arrayListOf()
            massSnaps = arrayListOf()
        }

        runCatching {
            internalSendDepth.incrementAndGet()
            sendMessageWithContentMethod.invoke(
                conversationManager,
                destinations.instanceNonNull(),
                messageContent.instanceNonNull(),
                callback
            )
        }.onFailure {
            internalSendDepth.decrementAndGet()
            context.log.error("Snapscore Booster failed to queue send for $conversationId", it)
            completion.complete(false)
            return false
        }

        internalSendDepth.decrementAndGet()
        return withTimeoutOrNull(SEND_TIMEOUT_MS) {
            completion.await()
        } == true
    }

    private fun createMessageContentFromOriginal(originalMessageJson: String): MessageContent {
        return MessageContent(
            context.gson.fromJson(originalMessageJson, context.classCache.localMessageContent)
        ).also { messageContent ->
            val visited = Collections.newSetFromMap(IdentityHashMap<Any, Boolean>())

            fun shouldScrubField(fieldName: String): Boolean {
                if (fieldName == "mId") return false
                return fieldName in setOf("mMessageId", "mQuotedMessageId") ||
                    fieldName.contains("AttemptId", ignoreCase = true) ||
                    fieldName.contains("ClientMessageId", ignoreCase = true) ||
                    fieldName.contains("ClientId", ignoreCase = true) ||
                    fieldName.contains("MessageUuid", ignoreCase = true) ||
                    fieldName.contains("UUID", ignoreCase = true)
            }

            fun scrubValue(value: Any?) {
                if (value == null || !visited.add(value)) return

                when (value) {
                    is String, is Number, is Boolean, is ByteArray, is Enum<*> -> return
                    is Iterable<*> -> {
                        value.forEach { scrubValue(it) }
                        return
                    }
                    is Map<*, *> -> {
                        value.values.forEach { scrubValue(it) }
                        return
                    }
                }

                sequence<Class<*>> {
                    var current: Class<*>? = value.javaClass
                    while (current != null && current != Any::class.java && current != Object::class.java) {
                        yield(current)
                        current = current.superclass
                    }
                }.flatMap { it.declaredFields.asSequence() }
                    .forEach { field ->
                        runCatching {
                            field.isAccessible = true
                            if (shouldScrubField(field.name)) {
                                when (field.type) {
                                    java.lang.Long.TYPE -> field.setLong(value, 0L)
                                    java.lang.Integer.TYPE -> field.setInt(value, 0)
                                    java.lang.Boolean.TYPE -> field.setBoolean(value, false)
                                    else -> field.set(value, null)
                                }
                            } else {
                                scrubValue(field.get(value))
                            }
                        }
                    }
            }

            scrubValue(messageContent.instanceNonNull())
        }
    }
}
