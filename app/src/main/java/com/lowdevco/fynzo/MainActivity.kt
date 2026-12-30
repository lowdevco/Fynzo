package com.lowdevco.fynzo

import android.content.Intent
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import com.lowdevco.fynzo.ui.privacy.LockScreen
import com.lowdevco.fynzo.ui.privacy.PrivacyScreen
import kotlinx.coroutines.launch
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import com.lowdevco.fynzo.ui.AppChrome
import com.lowdevco.fynzo.ui.PageHeader
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.lowdevco.fynzo.ui.accounts.AccountsScreen
import com.lowdevco.fynzo.ui.budgets.BudgetsScreen
import com.lowdevco.fynzo.ui.categories.CategoriesScreen
import com.lowdevco.fynzo.ui.dashboard.DashboardScreen
import com.lowdevco.fynzo.ui.jars.JarsScreen
import com.lowdevco.fynzo.ui.stats.StatsScreen
import com.lowdevco.fynzo.ui.profile.ProfileScreen
import com.lowdevco.fynzo.update.checkForUpdate
import com.lowdevco.fynzo.work.runAutoAdd
import com.lowdevco.fynzo.ui.upcoming.UpcomingScreen
import com.lowdevco.fynzo.ui.fds.FdsScreen
import com.lowdevco.fynzo.ui.debts.DebtsScreen
import com.lowdevco.fynzo.ui.networth.NetWorthScreen
import com.lowdevco.fynzo.ui.subscriptions.SubscriptionsScreen
import com.lowdevco.fynzo.ui.settings.SettingsScreen
import com.lowdevco.fynzo.ui.LocalCurrency
import com.lowdevco.fynzo.data.ThemeMode
import androidx.compose.runtime.CompositionLocalProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lowdevco.fynzo.ui.theme.FynzoTheme
import com.lowdevco.fynzo.ui.theme.isDark
import androidx.activity.SystemBarStyle
import androidx.compose.runtime.DisposableEffect
import android.graphics.Color as AndroidColor
import com.lowdevco.fynzo.ui.transactions.TransactionsScreen

/** Intent action used by the "Add transaction" app shortcut and home-screen widget. */
const val ACTION_ADD_TRANSACTION = "com.lowdevco.fynzo.ADD_TRANSACTION"

/** Which page a notification opens. */
const val EXTRA_ROUTE = "route"

class MainActivity : ComponentActivity() {
    /** Bumped for every quick-add request; the Transactions screen opens its add form when it grows. */
    private val addRequests = mutableIntStateOf(0)

    private val openRoute = mutableStateOf<String?>(null)

    /** Other apps can start this activity too, so only known pages count. */
    private fun routeOf(intent: Intent) = intent.getStringExtra(EXTRA_ROUTE)?.takeIf { r -> Tab.entries.any { it.route == r } || MoreScreens.any { it.first == r } }

    override fun onStart() {
        super.onStart()
        (application as FynzoApp).lock.returned()
    }

    override fun onStop() {
        super.onStop()
        (application as FynzoApp).lock.left()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("add", addRequests.intValue)
        outState.putString(EXTRA_ROUTE, openRoute.value)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ACTION_ADD_TRANSACTION) addRequests.intValue++
        routeOf(intent)?.let { openRoute.value = it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            (application as FynzoApp).lock.opened()
            if (intent.action == ACTION_ADD_TRANSACTION) addRequests.intValue++
            openRoute.value = routeOf(intent)
        } else {
            // Still waiting behind the lock screen when Android recreated the activity.
            addRequests.intValue = savedInstanceState.getInt("add")
            openRoute.value = savedInstanceState.getString(EXTRA_ROUTE)
        }
        // Catch up auto-add entries now too, so opening the app shows them without waiting for the daily job.
        (application as FynzoApp).scope.launch { runAutoAdd(application as FynzoApp) }
        // At most once a day, and only if "Check for updates" is on (Settings).
        (application as FynzoApp).scope.launch { checkForUpdate(application as FynzoApp) }
        enableEdgeToEdge()
        val settings = (application as FynzoApp).settings
        setContent {
            val theme by settings.theme.collectAsStateWithLifecycle(ThemeMode.SYSTEM)
            val currency by settings.currency.collectAsStateWithLifecycle("INR")
            val dark = theme.isDark()
            // Status bar icons follow the app's theme, not the phone's.
            DisposableEffect(dark) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT) { dark },
                    navigationBarStyle = SystemBarStyle.auto(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT) { dark },
                )
                onDispose {}
            }
            FynzoTheme(dark) {
                val locked by (application as FynzoApp).lock.locked.collectAsStateWithLifecycle()
                val pinOn by settings.pinOn.collectAsStateWithLifecycle(false)
                // With a lock set, the app switcher shouldn't show the figures either.
                LaunchedEffect(pinOn) {
                    if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!pinOn)
                    else if (pinOn) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
                // While locked the app isn't drawn at all, so no dialog can show through; the open page comes back after.
                val saved = rememberSaveableStateHolder()
                when (locked) {
                    null -> Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {}
                    true -> LockScreen()
                    false -> saved.SaveableStateProvider("app") {
                        CompositionLocalProvider(LocalCurrency provides currency) {
                            FynzoNav(addRequests.intValue, { addRequests.intValue++ }, { addRequests.intValue = 0 }, openRoute.value) { openRoute.value = null }
                        }
                    }
                }
            }
        }
    }
}

private enum class Tab(val route: String, val label: String, val icon: Int) {
    DASHBOARD("dashboard", "Home", R.drawable.ic_home),
    TRANSACTIONS("transactions", "Transactions", R.drawable.ic_activity),
    BUDGETS("budgets", "Budgets", R.drawable.ic_budgets),
    MORE("more", "More", R.drawable.ic_more),
}

/** Put clearance after the final item, never around the scrolling viewport. */
@Composable
internal fun PaddingValues.withDockSpace(inset: androidx.compose.ui.unit.Dp = 0.dp): PaddingValues {
    val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
    return PaddingValues(
        start = calculateStartPadding(direction) + inset,
        end = calculateEndPadding(direction) + inset,
        top = calculateTopPadding() + inset,
        bottom = calculateBottomPadding() + 116.dp,
    )
}

@Composable
private fun Dock(route: String?, open: (String) -> Unit, add: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    // Fade only towards the gesture area, keeping the page visible beside the pill.
    val fade = Brush.verticalGradient(
        0f to colors.background.copy(alpha = 0f),
        .35f to colors.background.copy(alpha = .15f),
        .82f to colors.background.copy(alpha = .94f),
        1f to colors.background,
    )
    val dark = colors.surface.luminance() < .5f
    Box(Modifier.fillMaxWidth().background(fade).navigationBarsPadding()
        .padding(horizontal = 28.dp, vertical = 14.dp), contentAlignment = Alignment.Center) {
        Surface(
            modifier = Modifier.widthIn(max = 380.dp).fillMaxWidth(),
            shape = CircleShape,
            color = if (dark) Color(0xFF22252A).copy(alpha = 0.94f) else Color.White.copy(alpha = 0.96f),
            border = BorderStroke(0.75.dp, if (dark) Color.White.copy(alpha = .11f) else Color.Black.copy(alpha = .08f)),
            shadowElevation = 6.dp,
        ) {
            Row(Modifier.padding(horizontal = 6.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Tab.entries.forEach { tab ->
                    if (tab == Tab.BUDGETS) {
                        Box(Modifier.weight(1f).height(48.dp).clip(CircleShape)
                            .clickable(role = Role.Button, onClick = add), contentAlignment = Alignment.Center) {
                            Icon(painterResource(R.drawable.ic_plus), "Add transaction",
                                Modifier.size(38.dp).background(Color(0xFF009B3E), CircleShape).padding(7.dp),
                                tint = Color.White)
                        }
                    }
                    val selected = route == tab.route
                    val fill by animateColorAsState(if (selected) colors.primaryContainer else Color.Transparent)
                    Box(Modifier.weight(1f).height(48.dp).clip(CircleShape)
                        .selectable(selected, role = Role.Tab, onClick = { open(tab.route) }),
                        contentAlignment = Alignment.Center) {
                        Icon(painterResource(tab.icon), tab.label,
                            Modifier.size(42.dp).background(fill, CircleShape).padding(9.dp),
                            tint = if (selected) colors.primary else colors.onSurface)
                    }
                }
            }
        }
    }
}

/** Destinations available from More. Detail screens use their own back navigation. */
private val MoreScreens = listOf(
    Triple("accounts", "Accounts", "Balances, cards and transfers"),
    Triple("profile", "Profile & sync", "Sign in with Google to sync with your own Drive"),
    Triple("upcoming", "Upcoming", "Bills, salary, EMIs, card bills and dues in one timeline"),
    Triple("stats", "Stats", "Income, spending, savings rate and categories by month or year"),
    Triple("networth", "Net worth", "Accounts, investments, gold, PPF and loans in one view"),
    Triple("categories", "Categories", "Income and expense categories and colours"),
    Triple("goals", "Savings Jars", "Set money aside for goals; add or take out any time"),
    Triple("fds", "Fixed deposits", "FDs with interest, maturity and closing"),
    Triple("subscriptions", "Recurring", "Bills, salary and EMIs"),
    Triple("debts", "Lend & Borrow", "Money friends owe you, and you owe them"),
    Triple("privacy", "Privacy", "Optional PIN and fingerprint lock"),
    Triple("settings", "Settings", "Currency, theme, notifications and backup"),
)

@Composable
private fun FynzoNav(addRequests: Int, onQuickAdd: () -> Unit, onHandled: () -> Unit, openRoute: String?, onOpened: () -> Unit) {
    val nav = rememberNavController()
    fun openTab(route: String) {
        // Save tab state, but never reopen a nested detail page as a tab destination.
        while (nav.currentDestination != null && Tab.entries.none { it.route == nav.currentDestination?.route }) {
            if (!nav.popBackStack()) break
        }
        if (nav.currentDestination?.route == route) return
        nav.navigate(route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    LaunchedEffect(addRequests) {
        if (addRequests > 0 && nav.currentDestination?.route != Tab.TRANSACTIONS.route) {
            openTab(Tab.TRANSACTIONS.route)
        }
    }
    LaunchedEffect(openRoute) {
        if (openRoute == null) return@LaunchedEffect
        if (Tab.entries.any { it.route == openRoute }) openTab(openRoute) else nav.navigate(openRoute) { launchSingleTop = true }
        onOpened()
    }
    val current by nav.currentBackStackEntryAsState()
    val route = current?.destination?.route
    AppChrome(openProfile = { nav.navigate("profile") { launchSingleTop = true } }) {
        Box(Modifier.fillMaxSize()) {
            NavHost(
                navController = nav,
                startDestination = Tab.DASHBOARD.route,
                modifier = Modifier.fillMaxSize(),
            ) {
                composable(Tab.DASHBOARD.route) { DashboardScreen(onOpen = { if (it == "transactions") openTab(it) else nav.navigate(it) }) }
                composable(Tab.TRANSACTIONS.route) { TransactionsScreen(addRequest = addRequests, onHandled = onHandled, onAccounts = { nav.navigate("accounts") }) }
                composable(Tab.BUDGETS.route) { BudgetsScreen() }
                composable("accounts") { AccountsScreen(onBack = nav::popBackStack) }
                composable(Tab.MORE.route) { MoreScreen { nav.navigate(it) } }
                composable("categories") { CategoriesScreen(onBack = nav::popBackStack) }
                composable("goals") { JarsScreen(onBack = nav::popBackStack) }
                composable("profile") { ProfileScreen(onBack = nav::popBackStack, onPrivacy = { nav.navigate("privacy") }) }
                composable("privacy") { PrivacyScreen(onBack = nav::popBackStack) }
                composable("upcoming") { UpcomingScreen(onBack = nav::popBackStack) }
                composable(
                    "stats?month={month}",
                    arguments = listOf(navArgument("month") { type = NavType.StringType; nullable = true; defaultValue = null }),
                ) { StatsScreen(onBack = nav::popBackStack, month = it.arguments?.getString("month")) }
                composable("fds") { FdsScreen(onBack = nav::popBackStack) }
                composable("subscriptions") { SubscriptionsScreen(onBack = nav::popBackStack) }
                composable("debts") { DebtsScreen(onBack = nav::popBackStack) }
                composable("networth") { NetWorthScreen(onBack = nav::popBackStack) }
                composable("settings") { SettingsScreen(onBack = nav::popBackStack) }
            }
            // Only the pill covers the scrolling surface. No full-width bottom bar.
            val topRoute = if (MoreScreens.any { it.first == route?.substringBefore('?') }) Tab.MORE.route else route
            Box(Modifier.align(Alignment.BottomCenter)) {
                Dock(topRoute, { target ->
                    if (route != target) openTab(target)
                }, onQuickAdd)
            }
        }
    }
}

private fun moreIcon(route: String): Int = when (route) {
    "accounts" -> R.drawable.ic_wallet
    "stats" -> R.drawable.ic_stats
    "networth" -> R.drawable.ic_networth
    "categories" -> R.drawable.ic_categories
    "upcoming" -> R.drawable.ic_upcoming
    "subscriptions" -> R.drawable.ic_recurring
    "goals" -> R.drawable.ic_jars
    "fds" -> R.drawable.ic_fds
    "debts" -> R.drawable.ic_debts
    "profile" -> R.drawable.ic_profile
    "privacy" -> R.drawable.ic_fingerprint
    else -> R.drawable.ic_settings
}

private fun moreBadgeColor(route: String): Color = when (route) {
    "accounts" -> Color(0xFF6366F1)
    "stats" -> Color(0xFF00A746)
    "networth" -> Color(0xFF8B5CF6)
    "categories" -> Color(0xFF64748B)
    "upcoming" -> Color(0xFF00A746)
    "subscriptions" -> Color(0xFF3B82F6)
    "goals" -> Color(0xFF10B981)
    "fds" -> Color(0xFFF59E0B)
    "debts" -> Color(0xFFEC4899)
    "profile" -> Color(0xFF00A746)
    "privacy" -> Color(0xFF0EA5E9)
    else -> Color(0xFF475569)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoreScreen(open: (String) -> Unit) {
    Scaffold(topBar = { PageHeader("More") }) { padding ->
        LazyColumn(contentPadding = padding.withDockSpace(16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)) {
            val groups = listOf(
                "Money" to listOf("accounts", "stats", "networth", "categories"),
                "Planning" to listOf("upcoming", "subscriptions", "goals", "fds", "debts"),
                "Preferences" to listOf("profile", "privacy", "settings"),
            )
            groups.forEach { (section, routes) ->
                item(key = section) {
                    com.lowdevco.fynzo.ui.InsetGroup(section) {
                        routes.forEachIndexed { index, route ->
                            val (_, title, description) = MoreScreens.first { it.first == route }
                            if (index > 0) com.lowdevco.fynzo.ui.InsetDivider()
                            Row(
                                Modifier.fillMaxWidth().clickable { open(route) }.padding(horizontal = 14.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    Modifier.size(32.dp)
                                        .clip(androidx.compose.foundation.shape.RoundedCornerShape(9.dp))
                                        .background(moreBadgeColor(route)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        painterResource(moreIcon(route)),
                                        null,
                                        Modifier.size(18.dp),
                                        tint = Color.White,
                                    )
                                }
                                Column(Modifier.weight(1f)) {
                                    Text(title, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
