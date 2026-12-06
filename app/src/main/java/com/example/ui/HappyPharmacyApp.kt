package com.example.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.domain.model.AccountCategory
import com.example.domain.model.SyncMode
import com.example.ui.screens.AccountDetailScreen
import com.example.ui.screens.AccountListScreen
import com.example.ui.screens.AuditLogScreen
import com.example.ui.screens.BackupRestoreScreen
import com.example.ui.screens.BusinessSettingsScreen
import com.example.ui.screens.CreateInvoiceScreen
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.DesktopPairingScreen
import com.example.ui.screens.DesktopSyncHubScreen
import com.example.ui.screens.FinancialReportsScreen
import com.example.ui.screens.InvoiceHistoryScreen
import com.example.ui.screens.InvoicePreviewScreen
import com.example.ui.screens.MigrationWizardScreen
import com.example.ui.screens.MoreHubScreen
import com.example.ui.screens.SyncConflictsScreen
import com.example.ui.screens.SyncStatusPill
import com.example.ui.theme.AppColorPalette
import com.example.ui.theme.AppThemeMode
import com.example.ui.theme.LocalKhataColors

object KhataRoutes {
    const val DASHBOARD = "dashboard"
    const val CUSTOMERS = "customers"
    const val SUPPLIERS = "suppliers"
    const val BILLING = "billing"
    const val MORE = "more"
    const val ACCOUNT_DETAIL = "account_detail/{accountId}"
    const val CREATE_INVOICE = "create_invoice"
    const val INVOICE_PREVIEW = "invoice_preview/{invoiceId}"
    const val REPORTS = "financial_reports"
    const val SETTINGS = "business_settings"
    const val BACKUP = "backup_restore"
    const val AUDIT = "audit_log"
    const val SYNC_HUB = "desktop_sync_hub"
    const val PAIRING = "desktop_pairing"
    const val CONFLICTS = "sync_conflicts"
    const val MIGRATION = "migration_wizard"

    fun accountDetail(accountId: String) = "account_detail/$accountId"
    fun invoicePreview(invoiceId: String) = "invoice_preview/$invoiceId"
}

private data class TopLevelTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

private val TOP_LEVEL_TABS = listOf(
    TopLevelTab(KhataRoutes.DASHBOARD, "Home", Icons.Filled.Home, Icons.Outlined.Home),
    TopLevelTab(KhataRoutes.CUSTOMERS, "Customers", Icons.Filled.People, Icons.Outlined.People),
    TopLevelTab(KhataRoutes.SUPPLIERS, "Suppliers", Icons.Filled.Storefront, Icons.Outlined.Storefront),
    TopLevelTab(KhataRoutes.BILLING, "Billing", Icons.AutoMirrored.Filled.ReceiptLong, Icons.AutoMirrored.Outlined.ReceiptLong),
    TopLevelTab(KhataRoutes.MORE, "More", Icons.Filled.Menu, Icons.Outlined.Menu)
)

@Composable
fun HappyPharmacyApp(
    viewModel: KhataViewModel,
    syncViewModel: SyncViewModel? = null,
    colorPalette: AppColorPalette = AppColorPalette.NAVY_PLATINUM,
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    isDarkTheme: Boolean = false,
    onToggleTheme: () -> Unit = {},
    onSelectColorPalette: (AppColorPalette) -> Unit = {},
    onSelectThemeMode: (AppThemeMode) -> Unit = {}
) {
    val settings by viewModel.businessSettings.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val isTopLevel = TOP_LEVEL_TABS.any { it.route == currentRoute }

    val snackbarHostState = remember { SnackbarHostState() }
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()
    LaunchedEffect(snackbarMessage) {
        if (snackbarMessage != null) {
            snackbarHostState.showSnackbar(snackbarMessage!!)
            viewModel.clearSnackbar()
        }
    }

    val syncBanner = syncViewModel?.statusBanner?.collectAsStateWithLifecycle()?.value
    LaunchedEffect(syncBanner) {
        if (syncBanner != null) {
            snackbarHostState.showSnackbar(syncBanner)
            syncViewModel.clearBanner()
        }
    }

    val totalReceivables by viewModel.totalReceivablesPaise.collectAsStateWithLifecycle()
    val totalPayables by viewModel.totalPayablesPaise.collectAsStateWithLifecycle()
    val todayTxns by viewModel.todayTransactions.collectAsStateWithLifecycle()
    val recentCust by viewModel.recentCustomerActivity.collectAsStateWithLifecycle()
    val recentSupp by viewModel.recentSupplierActivity.collectAsStateWithLifecycle()
    val customers by viewModel.customers.collectAsStateWithLifecycle()
    val suppliers by viewModel.suppliers.collectAsStateWithLifecycle()
    val allAccounts by viewModel.allAccounts.collectAsStateWithLifecycle()
    val invoices by viewModel.invoices.collectAsStateWithLifecycle()
    val auditLogs by viewModel.auditLogs.collectAsStateWithLifecycle()
    val backupHistory by viewModel.backupHistory.collectAsStateWithLifecycle()
    val reportState by viewModel.reportState.collectAsStateWithLifecycle()

    val syncMeta = syncViewModel?.syncMeta?.collectAsStateWithLifecycle()?.value
    val pairedCredentials = syncViewModel?.pairedCredentials?.collectAsStateWithLifecycle()?.value
    val isSyncing = syncViewModel?.isSyncing?.collectAsStateWithLifecycle()?.value ?: false
    val sseState = syncViewModel?.sseConnectionState?.collectAsStateWithLifecycle()?.value
        ?: com.example.data.remote.SseConnectionState.DISCONNECTED
    val pendingCount = syncViewModel?.pendingCount?.collectAsStateWithLifecycle()?.value ?: 0
    val pendingOps = syncViewModel?.pendingOps?.collectAsStateWithLifecycle()?.value ?: emptyList()
    val openConflicts = syncViewModel?.openConflicts?.collectAsStateWithLifecycle()?.value ?: emptyList()

    fun navigateTopLevel(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavRail = maxWidth >= 700.dp

        Row(modifier = Modifier.fillMaxSize()) {
            if (useNavRail && isTopLevel) {
                NavigationRail(
                    containerColor = LocalKhataColors.current.frostedBar
                ) {
                    TOP_LEVEL_TABS.forEach { tab ->
                        val selected = currentRoute == tab.route
                        NavigationRailItem(
                            selected = selected,
                            onClick = { navigateTopLevel(tab.route) },
                            icon = {
                                Icon(
                                    imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                    contentDescription = tab.label
                                )
                            },
                            label = { Text(tab.label) },
                            colors = NavigationRailItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            modifier = Modifier.testTag("nav_${tab.route}")
                        )
                    }
                }
                VerticalDivider(thickness = 1.dp, color = LocalKhataColors.current.hairline)
            }

            Scaffold(
                modifier = Modifier.weight(1f),
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(snackbarHostState) },
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                bottomBar = {
                    if (!useNavRail && isTopLevel) {
                        Column {
                            HorizontalDivider(thickness = 1.dp, color = LocalKhataColors.current.hairline)
                            NavigationBar(
                                containerColor = LocalKhataColors.current.frostedBar,
                                tonalElevation = 0.dp
                            ) {
                                TOP_LEVEL_TABS.forEach { tab ->
                                    val selected = currentRoute == tab.route
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { navigateTopLevel(tab.route) },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                                contentDescription = tab.label
                                            )
                                        },
                                        label = { Text(tab.label, maxLines = 1) },
                                        colors = NavigationBarItemDefaults.colors(
                                            selectedIconColor = MaterialTheme.colorScheme.primary,
                                            selectedTextColor = MaterialTheme.colorScheme.primary,
                                            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                        ),
                                        modifier = Modifier.testTag("nav_${tab.route}")
                                    )
                                }
                            }
                        }
                    }
                }
            ) { innerPadding ->
                NavHost(
                    navController = navController,
                    startDestination = KhataRoutes.DASHBOARD,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    composable(KhataRoutes.DASHBOARD) {
                        DashboardScreen(
                            settings = settings,
                            totalReceivablesPaise = totalReceivables,
                            totalPayablesPaise = totalPayables,
                            todayTransactions = todayTxns,
                            recentCustomerActivity = recentCust,
                            recentSupplierActivity = recentSupp,
                            allAccounts = allAccounts,
                            invoices = invoices,
                            onOpenAccount = { id -> navController.navigate(KhataRoutes.accountDetail(id)) },
                            onOpenCustomers = { navigateTopLevel(KhataRoutes.CUSTOMERS) },
                            onOpenSuppliers = { navigateTopLevel(KhataRoutes.SUPPLIERS) },
                            onNewInvoice = { navController.navigate(KhataRoutes.CREATE_INVOICE) },
                            onOpenInvoice = { id -> navController.navigate(KhataRoutes.invoicePreview(id)) },
                            isDarkTheme = isDarkTheme,
                            onToggleTheme = onToggleTheme,
                            syncStatusPill = if (syncViewModel != null && syncMeta != null) {
                                {
                                    SyncStatusPill(
                                        syncMeta = syncMeta,
                                        isPaired = pairedCredentials != null,
                                        isSyncing = isSyncing,
                                        pendingCount = pendingCount,
                                        conflictCount = openConflicts.size,
                                        onClick = { navController.navigate(KhataRoutes.SYNC_HUB) },
                                        sseState = sseState
                                    )
                                }
                            } else null
                        )
                    }

                    composable(KhataRoutes.CUSTOMERS) {
                        AccountListScreen(
                            category = AccountCategory.CUSTOMER,
                            accounts = customers,
                            totalOutstandingPaise = totalReceivables,
                            onOpenAccount = { id -> navController.navigate(KhataRoutes.accountDetail(id)) },
                            onCreateAccount = { name, phone, addr, gstin, notes ->
                                viewModel.createAccount(AccountCategory.CUSTOMER, name, phone, addr, gstin, notes)
                            }
                        )
                    }

                    composable(KhataRoutes.SUPPLIERS) {
                        AccountListScreen(
                            category = AccountCategory.SUPPLIER,
                            accounts = suppliers,
                            totalOutstandingPaise = totalPayables,
                            onOpenAccount = { id -> navController.navigate(KhataRoutes.accountDetail(id)) },
                            onCreateAccount = { name, phone, addr, gstin, notes ->
                                viewModel.createAccount(AccountCategory.SUPPLIER, name, phone, addr, gstin, notes)
                            }
                        )
                    }

                    composable(
                        route = KhataRoutes.ACCOUNT_DETAIL,
                        arguments = listOf(navArgument("accountId") { type = NavType.StringType })
                    ) { backStackEntry ->
                        val accountId = backStackEntry.arguments?.getString("accountId").orEmpty()
                        val account by remember(accountId) { viewModel.observeAccount(accountId) }
                            .collectAsStateWithLifecycle(initialValue = null)
                        val transactions by remember(accountId) { viewModel.observeAccountTransactions(accountId) }
                            .collectAsStateWithLifecycle(initialValue = emptyList())

                        AccountDetailScreen(
                            account = account,
                            transactions = transactions,
                            settings = settings,
                            onBack = { navController.popBackStack() },
                            onUpdateAccount = { name, phone, addr, gstin, notes ->
                                viewModel.updateAccount(accountId, name, phone, addr, gstin, notes)
                            },
                            onPostTransaction = { type, amount, method, desc, key, onDone ->
                                viewModel.postTransaction(
                                    accountId = accountId,
                                    type = type,
                                    amountPaise = amount,
                                    paymentMethod = method,
                                    description = desc,
                                    transactionDateMs = System.currentTimeMillis(),
                                    idempotencyKey = key
                                ) { res -> onDone(res.getOrNull()) }
                            },
                            onReverseTransaction = { txnId, reason, corrPaise, corrDesc, onDone ->
                                viewModel.reverseTransaction(txnId, reason, corrPaise, corrDesc, onDone)
                            }
                        )
                    }

                    composable(KhataRoutes.BILLING) {
                        InvoiceHistoryScreen(
                            invoices = invoices,
                            settings = settings,
                            onCreateInvoice = { navController.navigate(KhataRoutes.CREATE_INVOICE) },
                            onOpenInvoice = { id -> navController.navigate(KhataRoutes.invoicePreview(id)) }
                        )
                    }

                    composable(KhataRoutes.CREATE_INVOICE) {
                        CreateInvoiceScreen(
                            customers = customers,
                            settings = settings,
                            onBack = { navController.popBackStack() },
                            onSaveInvoice = { custId, pName, pAddr, pPhone, dName, dReg, dateMs, remark, lines, postKhata, key ->
                                viewModel.createInvoice(
                                    customerAccountId = custId,
                                    patientName = pName,
                                    patientAddress = pAddr,
                                    patientPhone = pPhone,
                                    doctorName = dName,
                                    doctorRegNo = dReg,
                                    invoiceDateMs = dateMs,
                                    remark = remark,
                                    lines = lines,
                                    postToCustomerKhata = postKhata,
                                    idempotencyKey = key
                                ) { created ->
                                    navController.navigate(KhataRoutes.invoicePreview(created.invoice.id)) {
                                        popUpTo(KhataRoutes.CREATE_INVOICE) { inclusive = true }
                                    }
                                }
                            }
                        )
                    }

                    composable(
                        route = KhataRoutes.INVOICE_PREVIEW,
                        arguments = listOf(navArgument("invoiceId") { type = NavType.StringType })
                    ) { backStackEntry ->
                        val invoiceId = backStackEntry.arguments?.getString("invoiceId").orEmpty()
                        val invoiceWithItems by remember(invoiceId) { viewModel.observeInvoice(invoiceId) }
                            .collectAsStateWithLifecycle(initialValue = null)
                        InvoicePreviewScreen(
                            invoiceWithItems = invoiceWithItems,
                            settings = settings,
                            onCancelInvoice = { id, reason ->
                                viewModel.cancelInvoice(id, reason)
                            },
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable(KhataRoutes.MORE) {
                        val syncSubtitle = when {
                            pairedCredentials == null -> "Local Only • Pair with desktop over Wi-Fi HTTPS"
                            openConflicts.isNotEmpty() -> "${openConflicts.size} conflict(s) need review • ${pairedCredentials.desktopName}"
                            syncMeta?.syncMode == SyncMode.SHARED_ACTIVE ->
                                "Connected to ${pairedCredentials.desktopName} • $pendingCount pending"
                            else -> "Paired to ${pairedCredentials.desktopName} • Ready to migrate"
                        }
                        MoreHubScreen(
                            settings = settings,
                            colorPalette = colorPalette,
                            themeMode = themeMode,
                            isDarkTheme = isDarkTheme,
                            onSelectColorPalette = onSelectColorPalette,
                            onSelectThemeMode = onSelectThemeMode,
                            syncSummarySubtitle = syncSubtitle,
                            onOpenSyncHub = { navController.navigate(KhataRoutes.SYNC_HUB) },
                            onOpenReports = { navController.navigate(KhataRoutes.REPORTS) },
                            onOpenSettings = { navController.navigate(KhataRoutes.SETTINGS) },
                            onOpenBackup = { navController.navigate(KhataRoutes.BACKUP) },
                            onOpenAuditLog = { navController.navigate(KhataRoutes.AUDIT) }
                        )
                    }

                    composable(KhataRoutes.SYNC_HUB) {
                        if (syncViewModel != null && syncMeta != null) {
                            val desktopBackups by syncViewModel.desktopBackups.collectAsStateWithLifecycle()
                            DesktopSyncHubScreen(
                                syncMeta = syncMeta,
                                pairedCredentials = pairedCredentials,
                                visualFingerprint = syncViewModel.getVisualFingerprint(),
                                isSyncing = isSyncing,
                                pendingOps = pendingOps,
                                conflicts = openConflicts,
                                desktopBackups = desktopBackups,
                                onSyncNow = { syncViewModel.triggerSyncNow() },
                                onOpenPairing = {
                                    syncViewModel.clearPairingTransientState()
                                    navController.navigate(KhataRoutes.PAIRING)
                                },
                                onOpenMigration = { navController.navigate(KhataRoutes.MIGRATION) },
                                onOpenConflicts = { navController.navigate(KhataRoutes.CONFLICTS) },
                                onRotateToken = { syncViewModel.rotateDeviceToken() },
                                onRefreshDesktopBackups = { syncViewModel.refreshDesktopBackups() },
                                onTriggerDesktopBackup = { syncViewModel.triggerDesktopBackup() },
                                onUnpair = { syncViewModel.unpairDesktop() },
                                onBack = { navController.popBackStack() },
                                sseState = sseState,
                                onActivateSharedNow = { syncViewModel.activateSharedModeDirectly(0L) },
                                onFullResync = { syncViewModel.triggerFullResync() },
                                onUpdateDesktopIp = { newIp -> syncViewModel.updateDesktopAddress(newIp) }
                            )
                        }
                    }

                    composable(KhataRoutes.PAIRING) {
                        if (syncViewModel != null) {
                            val discovered by syncViewModel.discoveredDesktops.collectAsStateWithLifecycle()
                            val isDiscovering by syncViewModel.isDiscovering.collectAsStateWithLifecycle()
                            val probedCert by syncViewModel.probedCertificate.collectAsStateWithLifecycle()
                            val busy by syncViewModel.pairingBusy.collectAsStateWithLifecycle()
                            val err by syncViewModel.pairingError.collectAsStateWithLifecycle()
                            val justPaired by syncViewModel.justPaired.collectAsStateWithLifecycle()
                            val scanResetKey by syncViewModel.scanResetCounter.collectAsStateWithLifecycle()
                            DesktopPairingScreen(
                                discoveredDesktops = discovered,
                                isDiscovering = isDiscovering,
                                probedCertificate = probedCert,
                                isBusy = busy,
                                error = err,
                                justPaired = justPaired,
                                onDiscoverDesktops = { syncViewModel.discoverDesktopsOnWifi() },
                                onPairWithQr = { syncViewModel.pairWithQrCode(it) },
                                onProbeCertificate = { syncViewModel.probeManualDesktopCertificate(it) },
                                onPairWithManualCode = { url, pin, code ->
                                    syncViewModel.pairWithVerifiedManualCode(url, pin, code)
                                },
                                onGoToMigration = {
                                    syncViewModel.clearPairingTransientState()
                                    navController.navigate(KhataRoutes.MIGRATION) {
                                        popUpTo(KhataRoutes.PAIRING) { inclusive = true }
                                    }
                                },
                                onActivateSharedDirectly = { cursor ->
                                    syncViewModel.activateSharedModeDirectly(cursor) {
                                        syncViewModel.clearPairingTransientState()
                                        navController.popBackStack()
                                    }
                                },
                                onBack = { navController.popBackStack() },
                                scanResetKey = scanResetKey
                            )
                        }
                    }

                    composable(KhataRoutes.CONFLICTS) {
                        if (syncViewModel != null) {
                            SyncConflictsScreen(
                                conflicts = openConflicts,
                                onKeepServer = { syncViewModel.resolveConflictKeepServer(it) },
                                onKeepLocal = { syncViewModel.resolveConflictKeepLocal(it) },
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }

                    composable(KhataRoutes.MIGRATION) {
                        if (syncViewModel != null && syncMeta != null) {
                            val migrationState by syncViewModel.migrationState.collectAsStateWithLifecycle()
                            MigrationWizardScreen(
                                syncMeta = syncMeta,
                                state = migrationState,
                                onPreparePreBackup = syncViewModel::preparePreMigrationBackup,
                                onSelectLiveRoomSource = syncViewModel::selectLiveRoomMigrationSource,
                                onLoadBackupSource = syncViewModel::loadEncryptedBackupMigrationSource,
                                onRunPreflight = syncViewModel::runMigrationPreflight,
                                onStartOrResumeTransfer = syncViewModel::startOrResumeMigrationTransfer,
                                onConfirmSwitchToShared = {
                                    syncViewModel.confirmMigrationSwitchToSharedMode {
                                        navController.popBackStack()
                                    }
                                },
                                onResetWizard = syncViewModel::resetMigrationWizard,
                                onNotify = viewModel::postMessage,
                                onBack = { navController.popBackStack() }
                            )
                        }
                    }

                    composable(KhataRoutes.REPORTS) {
                        FinancialReportsScreen(
                            reportState = reportState,
                            onLoadReport = viewModel::loadFinancialReport,
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable(KhataRoutes.SETTINGS) {
                        BusinessSettingsScreen(
                            settings = settings,
                            colorPalette = colorPalette,
                            themeMode = themeMode,
                            isDarkTheme = isDarkTheme,
                            onSelectColorPalette = onSelectColorPalette,
                            onSelectThemeMode = onSelectThemeMode,
                            onSave = { updated ->
                                viewModel.updateSettings(updated) { navController.popBackStack() }
                            },
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable(KhataRoutes.BACKUP) {
                        BackupRestoreScreen(
                            history = backupHistory,
                            onPrepareEncryptedExport = viewModel::exportEncryptedBackup,
                            onRestoreEncryptedBytes = viewModel::restoreEncryptedBackup,
                            onNotify = viewModel::postMessage,
                            onBack = { navController.popBackStack() }
                        )
                    }

                    composable(KhataRoutes.AUDIT) {
                        AuditLogScreen(
                            logs = auditLogs,
                            onBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }
}
