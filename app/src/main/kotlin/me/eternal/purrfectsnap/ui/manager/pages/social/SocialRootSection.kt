package me.eternal.purrfectsnap.ui.manager.pages.social

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.RemoveRedEye
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavBackStackEntry
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.eternal.purrfectsnap.R
import me.eternal.purrfectsnap.common.data.MessagingFriendInfo
import me.eternal.purrfectsnap.common.data.MessagingGroupInfo
import me.eternal.purrfectsnap.common.data.MessagingRuleType
import me.eternal.purrfectsnap.common.data.SocialScope
import me.eternal.purrfectsnap.common.ui.rememberAsyncMutableState
import me.eternal.purrfectsnap.common.util.snap.BitmojiSelfie
import me.eternal.purrfectsnap.storage.*
import me.eternal.purrfectsnap.ui.manager.Routes
import me.eternal.purrfectsnap.ui.manager.ManagerTheme
import me.eternal.purrfectsnap.ui.manager.theme.PurrfectPalette
import me.eternal.purrfectsnap.ui.util.purrfectSwitchColors
import me.eternal.purrfectsnap.ui.util.coil.BitmojiImage

class SocialRootSection : Routes.Route() {
    internal var friendList: List<MessagingFriendInfo> by mutableStateOf(emptyList())
    internal var groupList: List<MessagingGroupInfo> by mutableStateOf(emptyList())

    internal data class SocialTabSpec(
        val title: String,
        val icon: ImageVector
    )

    internal data class AutoSendScopeItem(
        val id: String,
        val scope: SocialScope,
        val title: String,
        val subtitle: String,
        val friend: MessagingFriendInfo? = null,
        val group: MessagingGroupInfo? = null
    )

    internal fun updateScopeLists() {
        context.coroutineScope.launch {
            friendList = context.database.getFriends(descOrder = true)
            groupList = context.database.getGroups()
        }
    }

    internal fun requestLatestSnapshot() {
        context.requestSocialSnapshotRefresh()
    }

    @Composable
    internal fun ScopeList(
        scope: SocialScope,
        friends: List<MessagingFriendInfo>,
        groups: List<MessagingGroupInfo>
    ) {
        val remainingHours = remember { context.config.root.streaksReminder.remainingHours.get() }
        val list = when (scope) {
            SocialScope.GROUP -> groups
            SocialScope.FRIEND -> friends
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize(),
            contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = routes.bottomPadding + 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            val listSize = list.size

            if (listSize == 0) {
                item {
                    EmptyState(scope)
                }
            }

            items(listSize) { index ->
                val friend = if (scope == SocialScope.FRIEND) list[index] as MessagingFriendInfo else null
                val group = if (scope == SocialScope.GROUP) list[index] as MessagingGroupInfo else null
                val id = friend?.userId ?: group?.conversationId.orEmpty()

                SocialCard(
                    scope = scope,
                    friend = friend,
                    group = group,
                    onManage = {
                        routes.manageScope.navigate {
                            put("id", id)
                            put("scope", scope.key)
                        }
                    },
                    onPreview = {
                        routes.messagingPreview.navigate {
                            put("id", id)
                            put("scope", scope.key)
                        }
                    },
                    remainingHours = remainingHours
                )
            }
        }
    }

    @Composable
    internal fun AutoSendSnapsList(
        friends: List<MessagingFriendInfo>,
        groups: List<MessagingGroupInfo>
    ) {
        val boosterConfig = context.config.root.messaging.snapscoreBooster
        var selectedTargetIds by remember { mutableStateOf(emptySet<String>()) }
        var boosterEnabled by remember { mutableStateOf(boosterConfig.globalState == true) }
        var snapsPerMinute by remember { mutableIntStateOf(boosterConfig.snapsPerMinute.get()) }

        LaunchedEffect(Unit) {
            selectedTargetIds = context.database.getRuleIds(MessagingRuleType.AUTO_SEND_SNAPS.key).toSet()
        }

        LaunchedEffect(friendList, groupList) {
            selectedTargetIds = context.database.getRuleIds(MessagingRuleType.AUTO_SEND_SNAPS.key).toSet()
        }

        val trackedIds = remember(friendList, groupList) {
            (friendList.map { it.userId } + groupList.map { it.conversationId }).toSet()
        }
        val visibleItems = remember(friends, groups) {
            buildList {
                addAll(friends.map {
                    AutoSendScopeItem(
                        id = it.userId,
                        scope = SocialScope.FRIEND,
                        title = it.displayName ?: it.mutableUsername,
                        subtitle = it.mutableUsername,
                        friend = it
                    )
                })
                addAll(groups.map {
                    AutoSendScopeItem(
                        id = it.conversationId,
                        scope = SocialScope.GROUP,
                        title = it.name,
                        subtitle = "${it.participantsCount} members",
                        group = it
                    )
                })
            }
        }
        val sortedItems = remember(visibleItems, selectedTargetIds) {
            visibleItems.sortedWith(
                compareByDescending<AutoSendScopeItem> { selectedTargetIds.contains(it.id) }
                    .thenBy { it.title.lowercase() }
            )
        }
        val selectedRecipientCount = remember(selectedTargetIds, trackedIds) {
            selectedTargetIds.count { it in trackedIds }
        }
        val secondsPerSnap = remember(snapsPerMinute) {
            60f / snapsPerMinute.coerceAtLeast(1)
        }

        fun persistBoosterConfig(enabled: Boolean = boosterEnabled, rate: Int = snapsPerMinute) {
            boosterConfig.globalState = enabled
            boosterConfig.snapsPerMinute.set(rate)
            context.config.writeConfig()
        }

        fun toggleTarget(id: String, enabled: Boolean) {
            selectedTargetIds = if (enabled) {
                selectedTargetIds + id
            } else {
                selectedTargetIds - id
            }
            context.database.setRule(id, MessagingRuleType.AUTO_SEND_SNAPS.key, enabled)
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 10.dp, end = 10.dp, bottom = routes.bottomPadding + 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                AutoSendSnapsOverviewCard(
                    enabled = boosterEnabled,
                    onEnabledChange = {
                        boosterEnabled = it
                        persistBoosterConfig(enabled = it)
                    },
                    snapsPerMinute = snapsPerMinute,
                    onRateChange = { updatedRate ->
                        snapsPerMinute = updatedRate.coerceIn(1, 120)
                        persistBoosterConfig(rate = snapsPerMinute)
                    },
                    selectedRecipientCount = selectedRecipientCount,
                    secondsPerSnap = secondsPerSnap
                )
            }

            if (sortedItems.isEmpty()) {
                item {
                    val hasTrackedScopes = friendList.isNotEmpty() || groupList.isNotEmpty()
                    AutoSendSnapsEmptyState(
                        searching = hasTrackedScopes,
                        title = if (hasTrackedScopes) {
                            translation.getOrNull("auto_send_snaps.no_results_title") ?: "No matching recipients"
                        } else {
                            translation.getOrNull("auto_send_snaps.empty_title") ?: "No tracked recipients yet"
                        },
                        subtitle = if (hasTrackedScopes) {
                            translation.getOrNull("auto_send_snaps.no_results_subtitle")
                                ?: "Adjust your search or add more friends and groups."
                        } else {
                            translation.getOrNull("auto_send_snaps.empty_subtitle")
                                ?: "Use the + button to sync friends or groups, then toggle who should receive boosted snaps."
                        }
                    )
                }
            }

            items(sortedItems.size) { index ->
                val item = sortedItems[index]
                AutoSendScopeCard(
                    item = item,
                    enabled = selectedTargetIds.contains(item.id),
                    onEnabledChange = { toggleTarget(item.id, it) },
                    onManage = {
                        routes.manageScope.navigate {
                            put("id", item.id)
                            put("scope", item.scope.key)
                        }
                    }
                )
            }
        }
    }

    override val floatingActionButton: @Composable () -> Unit = {
        var addFriendDialog by remember { mutableStateOf(null as AddFriendDialog?) }

        if (addFriendDialog != null) {
            addFriendDialog?.Content {
                addFriendDialog = null
            }
            DisposableEffect(Unit) {
                onDispose {
                    updateScopeLists()
                }
            }
        }

        FloatingActionButton(
            onClick = {
                addFriendDialog = AddFriendDialog(
                    context,
                    AddFriendDialog.Actions(
                        onFriendState = { friend, state ->
                            if (state) {
                                context.bridgeService?.triggerScopeSync(
                                    SocialScope.FRIEND,
                                    friend.userId
                                )
                            } else {
                                context.database.deleteFriend(friend.userId)
                            }
                        },
                        onGroupState = { group, state ->
                            if (state) {
                                context.bridgeService?.triggerScopeSync(
                                    SocialScope.GROUP,
                                    group.conversationId
                                )
                            } else {
                                context.database.deleteGroup(group.conversationId)
                            }
                        },
                        getFriendState = { friend -> context.database.getFriendInfo(friend.userId) != null },
                        getGroupState = { group -> context.database.getGroupInfo(group.conversationId) != null }
                    ),
                    pinnedIds = (friendList.map { it.userId } + groupList.map { it.conversationId }).reversed(),
                )
            },
            modifier = Modifier
                .padding(10.dp)
                .shadow(14.dp, RoundedCornerShape(20.dp), clip = false),
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onPrimary,
            shape = RoundedCornerShape(20.dp),
            elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 0.dp, pressedElevation = 0.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .background(
                        brush = Brush.linearGradient(listOf(PurrfectPalette.glowPrimary, PurrfectPalette.glowSecondary)),
                        shape = RoundedCornerShape(18.dp)
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(18.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }

    override val content: @Composable (NavBackStackEntry) -> Unit = { nav ->
        val themeId by produceState(initialValue = context.config.root.global.uiSettings.managerTheme.get()) {
            while (true) {
                delay(300)
                value = context.config.root.global.uiSettings.managerTheme.get()
            }
        }

        key(themeId) {
            with(ManagerTheme.fromId(themeId).theme) {
                this@SocialRootSection.SocialScreen(nav)
            }
        }
    }

    @Composable
    internal fun SocialCard(
        scope: SocialScope,
        friend: MessagingFriendInfo?,
        group: MessagingGroupInfo?,
        onManage: () -> Unit,
        onPreview: () -> Unit,
        remainingHours: Int
    ) {
        val cardGradient = Brush.linearGradient(
            listOf(
                PurrfectPalette.glowPrimary.copy(alpha = 0.22f),
                PurrfectPalette.glowSecondary.copy(alpha = 0.16f)
            )
        )
        ElevatedCard(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 88.dp)
                .border(1.dp, cardGradient, RoundedCornerShape(20.dp)),
            shape = RoundedCornerShape(20.dp),
            onClick = onManage,
            colors = CardDefaults.elevatedCardColors(
                containerColor = Color.Transparent
            )
        ) {
            Row(
                modifier = Modifier
                    .background(PurrfectPalette.cardOverlay, RoundedCornerShape(20.dp))
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (scope) {
                    SocialScope.GROUP -> {
                        val groupInfo = group ?: return@Row
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color.White.copy(alpha = 0.08f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Groups,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = groupInfo.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                fontSize = 15.sp
                            )
                            Text(
                                text = translation["groups_tab"],
                                color = PurrfectPalette.textSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }

                    SocialScope.FRIEND -> {
                        val friendInfo = friend ?: return@Row
                        val streaks by rememberAsyncMutableState(defaultValue = friendInfo.streaks) {
                            context.database.getFriendStreaks(friendInfo.userId)
                        }

                        BitmojiImage(
                            context = context,
                            url = BitmojiSelfie.getBitmojiSelfie(
                                friendInfo.selfieId,
                                friendInfo.bitmojiId,
                                BitmojiSelfie.BitmojiSelfieType.NEW_THREE_D
                            )
                        )

                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = friendInfo.displayName ?: friendInfo.mutableUsername,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                fontSize = 15.sp
                            )
                            Text(
                                text = friendInfo.mutableUsername,
                                maxLines = 1,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Light,
                                color = PurrfectPalette.textSecondary
                            )
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                streaks?.takeIf { it.notify }?.let { streaks ->
                                    Icon(
                                        imageVector = ImageVector.vectorResource(id = R.drawable.streak_icon),
                                        contentDescription = null,
                                        modifier = Modifier.height(18.dp),
                                        tint = if (streaks.isAboutToExpire(remainingHours))
                                            Color(0xFFFF6B9B)
                                        else PurrfectPalette.glowSecondary
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = translation.format(
                                            "streaks_expiration_short",
                                            "hours" to (((streaks.expirationTimestamp - System.currentTimeMillis()) / 3600000).toInt().takeIf { it > 0 } ?: 0)
                                                .toString()
                                        ),
                                        maxLines = 1,
                                        fontWeight = FontWeight.Medium,
                                        color = PurrfectPalette.textSecondary,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                }

                Surface(
                    onClick = onPreview,
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White.copy(alpha = 0.08f),
                    tonalElevation = 0.dp,
                    shadowElevation = 0.dp,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        PurrfectPalette.glowPrimary.copy(alpha = 0.22f),
                                        PurrfectPalette.glowSecondary.copy(alpha = 0.2f)
                                    )
                                ),
                                RoundedCornerShape(16.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.RemoveRedEye,
                            contentDescription = null,
                            tint = Color.White
                        )
                    }
                }
            }
        }
    }

    @Composable
    internal fun SocialHeader(
        tabs: List<SocialTabSpec>,
        pagerState: androidx.compose.foundation.pager.PagerState,
        onTabSelected: (Int) -> Unit,
        friendCount: Int,
        groupCount: Int,
        searchActive: Boolean,
        onSearchToggle: () -> Unit
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .padding(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()),
            shape = RoundedCornerShape(26.dp),
            color = Color.White.copy(alpha = 0.07f),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            border = BorderStroke(
                1.dp,
                Brush.linearGradient(
                    listOf(
                        PurrfectPalette.glowPrimary.copy(alpha = 0.55f),
                        PurrfectPalette.glowSecondary.copy(alpha = 0.35f)
                    )
                )
            )
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = translation["manager.routes.social"],
                            color = Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 18.sp
                        )
                    }
                    Row(
                        modifier = Modifier.wrapContentWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatPill(label = translation["friends_tab"], value = friendCount)
                        StatPill(label = translation["groups_tab"], value = groupCount)
                        IconButton(onClick = onSearchToggle) {
                            Icon(
                                imageVector = if (searchActive) Icons.Filled.Close else Icons.Filled.Search,
                                contentDescription = if (searchActive) translation["close_search_button_description"] else translation["search_button_description"],
                                tint = Color.White
                            )
                        }
                    }
                }
                SocialTabSwitcher(
                    tabs = tabs,
                    pagerState = pagerState,
                    onTabSelected = onTabSelected
                )
            }
        }
    }

    @Composable
    internal fun SocialTabSwitcher(
        tabs: List<SocialTabSpec>,
        pagerState: androidx.compose.foundation.pager.PagerState,
        onTabSelected: (Int) -> Unit
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            tabs.forEachIndexed { index, tab ->
                val selected = pagerState.currentPage == index
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = if (selected) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.06f),
                    border = if (selected) BorderStroke(1.dp, Brush.linearGradient(listOf(PurrfectPalette.glowPrimary, PurrfectPalette.glowSecondary))) else BorderStroke(
                        1.dp,
                        Color.White.copy(alpha = 0.12f)
                    ),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier
                            .clickable { onTabSelected(index) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = tab.icon,
                            contentDescription = null,
                            tint = Color.White
                        )
                        Text(
                            text = tab.title,
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }

    @Composable
    internal fun AutoSendSnapsOverviewCard(
        enabled: Boolean,
        onEnabledChange: (Boolean) -> Unit,
        snapsPerMinute: Int,
        onRateChange: (Int) -> Unit,
        selectedRecipientCount: Int,
        secondsPerSnap: Float
    ) {
        val shape = RoundedCornerShape(22.dp)
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = shape,
            color = Color.White.copy(alpha = 0.05f),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            border = BorderStroke(
                1.dp,
                Brush.linearGradient(
                    listOf(
                        PurrfectPalette.glowPrimary.copy(alpha = 0.42f),
                        PurrfectPalette.glowSecondary.copy(alpha = 0.3f)
                    )
                )
            )
        ) {
            Column(
                modifier = Modifier
                    .background(PurrfectPalette.cardOverlay, shape)
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = Color.White.copy(alpha = 0.08f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.Send,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = translation.getOrNull("auto_send_snaps.title") ?: "Snapscore Booster",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp
                        )
                        Text(
                            text = translation.getOrNull("auto_send_snaps.subtitle")
                                ?: "Send one snap manually, then fan it out to the selected recipients below.",
                            color = PurrfectPalette.textSecondary,
                            fontSize = 12.sp
                        )
                    }
                    Switch(
                        checked = enabled,
                        onCheckedChange = onEnabledChange,
                        colors = purrfectSwitchColors()
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    StatPill(
                        label = translation.getOrNull("auto_send_snaps.selected_label") ?: "Selected",
                        value = selectedRecipientCount
                    )
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color.White.copy(alpha = 0.08f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "$snapsPerMinute/min",
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold
                            )
                            Text(
                                text = translation.getOrNull("auto_send_snaps.rate_label") ?: "Rate",
                                color = PurrfectPalette.textSecondary,
                                fontSize = 12.sp
                            )
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = Color.White.copy(alpha = 0.08f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                    ) {
                        Text(
                            text = String.format("%.1fs gap", secondsPerSnap),
                            color = Color.White,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                Text(
                    text = translation.getOrNull("auto_send_snaps.rate_hint") ?: "Snaps per minute",
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AutoSendRateButton(label = "-") {
                        onRateChange(snapsPerMinute - 1)
                    }
                    Surface(
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(18.dp),
                        color = Color.White.copy(alpha = 0.06f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = snapsPerMinute.toString(),
                                color = Color.White,
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 18.sp
                            )
                            Text(
                                text = translation.getOrNull("auto_send_snaps.rate_supporting_text")
                                    ?: "Higher values shorten the delay between sends.",
                                color = PurrfectPalette.textSecondary,
                                fontSize = 11.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                    AutoSendRateButton(label = "+") {
                        onRateChange(snapsPerMinute + 1)
                    }
                }

                Text(
                    text = translation.getOrNull("auto_send_snaps.selection_hint")
                        ?: "Recipients are controlled by the toggles below. Existing friends and groups stay managed in the other tabs.",
                    color = PurrfectPalette.textSecondary,
                    fontSize = 12.sp
                )
            }
        }
    }

    @Composable
    internal fun AutoSendRateButton(
        label: String,
        onClick: () -> Unit
    ) {
        Surface(
            modifier = Modifier.size(width = 54.dp, height = 52.dp),
            shape = RoundedCornerShape(18.dp),
            color = Color.White.copy(alpha = 0.08f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
            onClick = onClick
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = label,
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }

    @Composable
    internal fun AutoSendScopeCard(
        item: AutoSendScopeItem,
        enabled: Boolean,
        onEnabledChange: (Boolean) -> Unit,
        onManage: () -> Unit
    ) {
        val cardGradient = Brush.linearGradient(
            listOf(
                PurrfectPalette.glowPrimary.copy(alpha = 0.22f),
                PurrfectPalette.glowSecondary.copy(alpha = 0.16f)
            )
        )
        ElevatedCard(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 88.dp)
                .border(1.dp, cardGradient, RoundedCornerShape(20.dp)),
            shape = RoundedCornerShape(20.dp),
            onClick = onManage,
            colors = CardDefaults.elevatedCardColors(containerColor = Color.Transparent)
        ) {
            Row(
                modifier = Modifier
                    .background(PurrfectPalette.cardOverlay, RoundedCornerShape(20.dp))
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (item.scope) {
                    SocialScope.FRIEND -> {
                        val friendInfo = item.friend ?: return@Row
                        BitmojiImage(
                            context = context,
                            url = BitmojiSelfie.getBitmojiSelfie(
                                friendInfo.selfieId,
                                friendInfo.bitmojiId,
                                BitmojiSelfie.BitmojiSelfieType.NEW_THREE_D
                            )
                        )
                    }

                    SocialScope.GROUP -> {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = Color.White.copy(alpha = 0.08f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Groups,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = item.title,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = item.subtitle,
                        color = PurrfectPalette.textSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (item.scope == SocialScope.FRIEND) {
                            translation.getOrNull("auto_send_snaps.friend_label") ?: "Friend"
                        } else {
                            translation.getOrNull("auto_send_snaps.group_label") ?: "Group"
                        },
                        color = if (enabled) PurrfectPalette.glowSecondary else PurrfectPalette.textSecondary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Switch(
                    checked = enabled,
                    onCheckedChange = onEnabledChange,
                    colors = purrfectSwitchColors()
                )
            }
        }
    }

    @Composable
    internal fun AutoSendSnapsEmptyState(
        searching: Boolean,
        title: String,
        subtitle: String
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            shape = RoundedCornerShape(20.dp),
            color = Color.White.copy(alpha = 0.05f),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.Start
            ) {
                Icon(
                    imageVector = if (searching) Icons.Filled.Search else Icons.AutoMirrored.Filled.Send,
                    contentDescription = null,
                    tint = PurrfectPalette.glowSecondary,
                    modifier = Modifier.size(26.dp)
                )
                Text(
                    text = title,
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp
                )
                Text(
                    text = subtitle,
                    color = PurrfectPalette.textSecondary,
                    fontSize = 12.sp
                )
            }
        }
    }

    @Composable
    internal fun EmptyState(scope: SocialScope) {
        val title = when (scope) {
            SocialScope.FRIEND -> translation.getOrNull("friends_empty_title") ?: translation["empty_hint"]
            SocialScope.GROUP -> translation.getOrNull("groups_empty_title") ?: translation["empty_hint"]
        }
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            shape = RoundedCornerShape(20.dp),
            color = Color.White.copy(alpha = 0.05f),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.Start
            ) {
                Icon(
                    imageVector = if (scope == SocialScope.FRIEND) Icons.Filled.People else Icons.Filled.Groups,
                    contentDescription = null,
                    tint = PurrfectPalette.glowSecondary,
                    modifier = Modifier.size(26.dp)
                )
                Text(
                    text = title ?: "",
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp
                )
                Text(
                    text = translation["social_empty_hint"] ?: "",
                    color = PurrfectPalette.textSecondary,
                    fontSize = 12.sp
                )
            }
        }
    }

    @Composable
    internal fun StatPill(label: String, value: Int) {
        Surface(
            shape = RoundedCornerShape(50),
            color = Color.White.copy(alpha = 0.08f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = value.toString(),
                    color = Color.White,
                    fontWeight = FontWeight.ExtraBold
                )
                Text(
                    text = label,
                    color = PurrfectPalette.textSecondary,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
