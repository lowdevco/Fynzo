package com.lowdevco.fynzo

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AccountBox
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.lowdevco.fynzo.ui.accounts.AccountsScreen
import com.lowdevco.fynzo.ui.categories.CategoriesScreen
import com.lowdevco.fynzo.ui.theme.FynzoTheme
import com.lowdevco.fynzo.ui.transactions.TransactionsScreen

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { FynzoTheme { FynzoNav() } }
    }
}

private enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    TRANSACTIONS("transactions", "Transactions", Icons.AutoMirrored.Filled.List),
    ACCOUNTS("accounts", "Accounts", Icons.Filled.AccountBox),
    CATEGORIES("categories", "Categories", Icons.Filled.Star),
}

@Composable
private fun FynzoNav() {
    val nav = rememberNavController()
    val current by nav.currentBackStackEntryAsState()
    Scaffold(
        bottomBar = {
            NavigationBar {
                Tab.entries.forEach { tab ->
                    NavigationBarItem(
                        selected = current?.destination?.route == tab.route,
                        onClick = {
                            nav.navigate(tab.route) {
                                popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(tab.icon, contentDescription = null) },
                        label = { Text(tab.label) },
                    )
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = nav,
            startDestination = Tab.TRANSACTIONS.route,
            modifier = Modifier.padding(padding).consumeWindowInsets(padding),
        ) {
            composable(Tab.TRANSACTIONS.route) { TransactionsScreen() }
            composable(Tab.ACCOUNTS.route) { AccountsScreen() }
            composable(Tab.CATEGORIES.route) { CategoriesScreen() }
        }
    }
}
