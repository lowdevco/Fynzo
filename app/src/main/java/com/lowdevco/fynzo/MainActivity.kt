package com.lowdevco.fynzo

import android.content.Intent
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import java.time.LocalDate
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AccountBox
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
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

class MainActivity : ComponentActivity() {
    /** Bumped for every quick-add request; the Transactions screen opens its add form when it grows. */
    private val addRequests = mutableIntStateOf(0)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ACTION_ADD_TRANSACTION) addRequests.intValue++
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null && intent.action == ACTION_ADD_TRANSACTION) addRequests.intValue++
        // Catch up auto-add entries now too, so opening the app shows them without waiting for the daily job.
        lifecycleScope.launch { (application as FynzoApp).db.subscriptions().runAutoAdd(LocalDate.now().toEpochDay()) }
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
                CompositionLocalProvider(LocalCurrency provides currency) {
                    FynzoNav(addRequests.intValue) { addRequests.intValue++ }
                }
            }
        }
    }
}

private enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    DASHBOARD("dashboard", "Home", Icons.Filled.Home),
    TRANSACTIONS("transactions", "Transactions", Icons.AutoMirrored.Filled.List),
    BUDGETS("budgets", "Budgets", Icons.Filled.ShoppingCart),
    ACCOUNTS("accounts", "Accounts", Icons.Filled.AccountBox),
    MORE("more", "More", Icons.Filled.Menu),
}

/** Screens opened from the More tab; the More tab stays highlighted on them. */
private val MoreScreens = listOf(
    Triple("profile", "Profile & sync", "Sign in with Google to sync with your own Drive"),
    Triple("upcoming", "Upcoming", "Bills, salary, EMIs, card bills and dues in one timeline"),
    Triple("stats", "Stats", "Income, spending, savings rate and categories by month or year"),
    Triple("networth", "Net worth", "Accounts, investments, gold, PPF and loans in one view"),
    Triple("categories", "Categories", "Income and expense categories and colours"),
    Triple("goals", "Savings Jars", "Set money aside for goals; add or take out any time"),
    Triple("fds", "Fixed deposits", "FDs with interest, maturity and closing"),
    Triple("subscriptions", "Recurring", "Bills, salary and EMIs"),
    Triple("debts", "Lend & Borrow", "Money friends owe you, and you owe them"),
    Triple("settings", "Settings", "Currency, theme and backup"),
)

@Composable
private fun FynzoNav(addRequests: Int, onQuickAdd: () -> Unit) {
    val nav = rememberNavController()
    fun openTab(route: String) = nav.navigate(route) {
        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
    LaunchedEffect(addRequests) { if (addRequests > 0) openTab(Tab.TRANSACTIONS.route) }
    val current by nav.currentBackStackEntryAsState()
    val route = current?.destination?.route
    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = route == tab.route || (tab == Tab.MORE && MoreScreens.any { it.first == route?.substringBefore('?') }),
                        onClick = { openTab(tab.route) },
                        icon = { Icon(tab.icon, contentDescription = null) },
                        label = { Text(tab.label, maxLines = 1) },
                    )
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = Tab.DASHBOARD.route,
            modifier = Modifier.padding(padding).consumeWindowInsets(padding),
        ) {
            composable(Tab.DASHBOARD.route) { DashboardScreen(onQuickAdd = onQuickAdd, onOpen = { nav.navigate(it) }) }
            composable(Tab.TRANSACTIONS.route) { TransactionsScreen(addRequest = addRequests) }
            composable(Tab.BUDGETS.route) { BudgetsScreen() }
            composable(Tab.ACCOUNTS.route) { AccountsScreen() }
            composable(Tab.MORE.route) { MoreScreen { nav.navigate(it) } }
            composable("categories") { CategoriesScreen(onBack = nav::popBackStack) }
            composable("goals") { JarsScreen(onBack = nav::popBackStack) }
            composable("profile") { ProfileScreen(onBack = nav::popBackStack) }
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
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MoreScreen(open: (String) -> Unit) {
    Scaffold(topBar = { TopAppBar(title = { Text("More") }) }) { padding ->
        LazyColumn(contentPadding = padding) {
            MoreScreens.forEach { (route, title, description) ->
                item(key = route) {
                    ListItem(
                        headlineContent = { Text(title) },
                        supportingContent = { Text(description) },
                        modifier = Modifier.clickable { open(route) },
                    )
                }
            }
        }
    }
}
