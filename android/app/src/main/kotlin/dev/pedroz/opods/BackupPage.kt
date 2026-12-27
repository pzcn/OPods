package dev.pedroz.opods

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

private fun backupDate(time: Long) =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.MEDIUM).format(Date(time))

private fun backupError(error: Exception): String = when ((error as? BackupFailure)?.code) {
    "davUrl" -> tr("请填写完整的 HTTPS 目录地址", "Enter the full HTTPS directory URL")
    "davFields" -> tr("请检查用户名，备份密码至少 8 位且应与登录密码不同", "Check your username and use a separate backup password of at least 8 characters")
    "davRedirect" -> tr("服务器要求跳转，请填写最终目录地址", "Enter the final directory URL without redirects")
    "davPath" -> tr("找不到目录或备份，请检查地址", "Directory or backup not found")
    "davAuth" -> tr("请检查账号、密码和目录权限", "Check your credentials and folder permissions")
    "davResponse" -> tr("请检查 WebDAV 目录地址", "Check the WebDAV directory URL")
    "davSpace" -> tr("服务器空间不足", "The server is out of space")
    "davKey" -> tr("无法读取账号，请重新配置", "Reconfigure your WebDAV account")
    "backupPassword" -> tr("备份密码不正确或文件已损坏", "Incorrect backup password or damaged file")
    "backupInvalid", "backupVersion", "backupTooLarge" -> tr("备份无效、过大或版本不受支持", "Invalid, oversized or unsupported backup")
    "backupReverted" -> tr("恢复失败，已还原本机数据", "Restore failed. Local data has been rolled back.")
    "backupRollback" -> tr("未完成回滚，请重启应用重试", "Rollback incomplete. Restart OPods to retry.")
    else -> tr("操作失败，请检查网络和服务器设置", "Check your connection and server settings")
}

@Composable internal fun Screen.BackupPage() = BackupContent(Page.Backup)
@Composable internal fun Screen.BackupServerPage() = BackupContent(Page.BackupServer)
@Composable internal fun Screen.BackupCloudPage() = BackupContent(Page.BackupCloud)

@Composable private fun Screen.BackupContent(page: Page) {
    val configuring = page == Page.BackupServer
    val cloud = page == Page.BackupCloud
    val leaving by rememberUpdatedState(LocalPageLeaving.current)
    val app = LocalContext.current.applicationContext
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var account by remember { mutableStateOf<DavAccount?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var accountError by remember { mutableStateOf<String?>(null) }
    var files by remember { mutableStateOf<List<DavFile>?>(null) }
    var selected by remember { mutableStateOf<DavFile?>(null) }
    var deleting by remember { mutableStateOf<DavFile?>(null) }
    var staged by remember { mutableStateOf<BackupSnapshot?>(null) }
    var restoring by remember { mutableStateOf(false) }

    LaunchedEffect(app, readOnly) {
        if (readOnly) return@LaunchedEffect
        try {
            account = withContext(Dispatchers.IO) { DavCredentials.load(app) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            accountError = backupError(BackupFailure("davKey"))
        }
        loaded = true
    }

    fun <T> work(task: () -> T, success: String? = null, done: (T) -> Unit = {}) {
        if (busy || readOnly || leaving) return
        busy = true
        accountError = null
        scope.launch {
            try {
                val value = withContext(Dispatchers.IO) { task() }
                done(value)
                if (success != null) {
                    haptics.result(true)
                    message(success)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                haptics.result(false)
                val reason = backupError(e)
                if (configuring || cloud && files == null) accountError = reason else message(reason)
            } finally {
                busy = false
                restoring = false
            }
        }
    }

    fun flush() = Live.address?.let { Live.service?.flushListening(it) }

    fun pick(export: Boolean) {
        if (busy) return
        busy = true
        if (export) flush()
        request(if (export) "backupExport" else "backupInspect") { result ->
            busy = false
            when (result) {
                true -> {
                    haptics.result(true)
                    message(tr("已保存备份", "Backup saved"))
                }
                is BackupSnapshot -> staged = result
                null -> haptics.result(false)
            }
        }
    }

    val saved = account
    when {
        configuring -> {
            if (!loaded) {
                kit.Progress(modifier = Modifier.fillMaxWidth())
                return
            }
            ServerForm(saved, busy, accountError, forget = {
                work({ DavCredentials.forget(app) }, tr("已移除本机账号", "Account removed from this device")) {
                    if (!leaving) back()
                }
            }) { candidate ->
                work({
                    WebDavBackup(candidate).test()
                    try { DavCredentials.save(app, candidate) } catch (_: Exception) { throw BackupFailure("davKey") }
                }, tr("连接成功，已保存", "Connected and saved")) {
                    if (!leaving) back()
                }
            }
        }
        cloud -> {
            if (!loaded) {
                kit.Progress(modifier = Modifier.fillMaxWidth())
                return
            }
            if (saved == null) {
                Hint(accountError ?: tr("请先设置 WebDAV 账号", "Set up WebDAV first"))
                return
            }
            fun refresh() = work({ WebDavBackup(saved).list() }) { files = it }
            LaunchedEffect(saved) { refresh() }
            if (files == null && accountError != null) {
                Hint(accountError.orEmpty())
                kit.Action(tr("重试", "Retry"), Modifier.fillMaxWidth()) { refresh() }
            }
            files?.let { entries ->
                if (entries.isEmpty()) Hint(tr("还没有云端备份", "No backups yet"))
                else {
                    var count by remember { mutableIntStateOf(15) }
                    kit.Panel {
                        entries.take(count).forEachIndexed { i, entry ->
                            if (i > 0) kit.Divider(56)
                            key(entry.name) {
                                CloudBackupRow(entry, !busy, selected == entry,
                                    select = { selected = it },
                                    download = { work({ WebDavBackup(saved).download(entry) }) { staged = it } },
                                    delete = { deleting = entry })
                            }
                        }
                        if (entries.size > count) kit.CommandRow(tr("显示更多", "Show more")) { count += 15 }
                    }
                }
            }
            deleting?.let { entry ->
                Confirm(tr("删除云端备份？", "Delete cloud backup?"), backupDate(entry.created),
                    { deleting = null }, tr("删除", "Delete")) {
                    work({ WebDavBackup(saved).delete(entry) }, tr("已删除备份", "Backup deleted")) {
                        files = files?.filterNot { it.name == entry.name }
                    }
                }
            }
        }
        else -> {
            Section(tr("本地备份", "Local backup"))
            kit.Panel {
                kit.CommandRow(tr("创建备份", "Create backup"), enabled = !busy, icon = R.drawable.ic_dash_backup) { pick(true) }
                kit.CommandRow(tr("从文件恢复", "Restore from file"), enabled = !busy, icon = R.drawable.ic_dash_history) { pick(false) }
            }
            Hint(tr("包含设置、耳机档案和健康记录。本地文件未加密，请妥善保管。",
                "Includes settings, earbuds and health history. Keep the unencrypted local file private."))

            Section("WebDAV")
            kit.Panel {
                kit.Link(Page.BackupServer.title, saved?.let { android.net.Uri.parse(it.url).host } ?: accountError,
                    enabled = loaded && !busy, icon = R.drawable.ic_dash_settings) { go(Page.BackupServer) }
                if (saved != null) {
                    kit.CommandRow(tr("立即备份", "Back up now"), enabled = !busy, icon = R.drawable.ic_dash_backup) {
                        flush()
                        work({ WebDavBackup(saved).upload(BackupArchive.capture(app)) }, tr("已加密上传", "Encrypted backup uploaded"))
                    }
                    kit.Link(Page.BackupCloud.title, enabled = !busy, icon = R.drawable.ic_dash_history) { go(Page.BackupCloud) }
                }
            }
            Hint(tr("仅在手动备份时加密上传到你的服务器。", "Backups are encrypted and uploaded only when you request it."))
        }
    }
    if (busy && !configuring && !restoring) kit.Progress(modifier = Modifier.fillMaxWidth())
    staged?.let { snapshot ->
        RestoreDialog(snapshot.created, dismiss = { staged = null }) { replace ->
            staged = null
            restoring = true
            flush()
            work({ BackupArchive.restore(app, snapshot, replace) }, tr("已恢复备份", "Backup restored")) {
                dashboardData.clear()
                command("backupApplied")
            }
        }
    }
    if (restoring) kit.Dialog(tr("正在恢复", "Restoring"), null, {}) { kit.Progress(modifier = Modifier.fillMaxWidth()) }
}

@Composable internal fun CloudBackupRow(
    entry: DavFile, enabled: Boolean, open: Boolean, select: (DavFile?) -> Unit,
    download: () -> Unit, delete: () -> Unit,
) {
    Box(Modifier.fillMaxWidth()) {
        kit.CommandRow(backupDate(entry.created), enabled = enabled, icon = R.drawable.ic_dash_history) { select(entry) }
        AnchoredActionPopup(open, { select(null) }) {
            kit.CommandRow(tr("下载并恢复", "Download and restore"), enabled = open && enabled, icon = R.drawable.ic_dash_history) {
                select(null)
                download()
            }
            kit.Divider(8)
            kit.CommandRow(tr("删除备份", "Delete backup"), enabled = open && enabled, icon = R.drawable.ic_detail_delete, destructive = true) {
                select(null)
                delete()
            }
        }
    }
}

@Composable internal fun RestoreDialog(time: Long, dismiss: () -> Unit, restore: (Boolean) -> Unit) {
    var replace by remember(time) { mutableStateOf(false) }
    var confirm by remember(time) { mutableStateOf(false) }
    if (confirm) {
        Confirm(tr("覆盖本机数据？", "Replace local data?"),
            tr("备份中没有的设置、耳机和历史记录将从本机移除。", "Settings, earbuds and records missing from the backup will be removed locally."),
            { confirm = false }, tr("覆盖恢复", "Replace")) { restore(true) }
        return
    }
    kit.Dialog(tr("恢复备份", "Restore backup"), null, dismiss, actions = {
        DialogActions(tr("取消", "Cancel"), tr("恢复", "Restore"), dismiss,
            { if (replace) confirm = true else restore(false) })
    }) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            kit.Label(backupDate(time), size = 14, color = colors.muted)
            SegmentedTabs(listOf(tr("合并", "Merge"), tr("覆盖", "Replace")), if (replace) 1 else 0) { replace = it == 1 }
            kit.Label(if (replace) tr("用备份替换本机数据。", "Replace local data with this backup.")
                else tr("只补充缺少的数据，冲突时保留本机记录。", "Add missing data and keep local records on conflicts."),
                size = 14, color = if (replace) colors.error else colors.muted)
        }
    }
}

@Composable private fun ServerForm(
    current: DavAccount?, busy: Boolean, failure: String?,
    forget: () -> Unit, save: (DavAccount) -> Unit,
) {
    var url by remember { mutableStateOf(current?.url ?: "https://") }
    var user by remember { mutableStateOf(current?.user.orEmpty()) }
    var password by remember { mutableStateOf(current?.password.orEmpty()) }
    var passphrase by remember { mutableStateOf(current?.passphrase.orEmpty()) }
    var remove by remember { mutableStateOf(false) }
    if (remove) {
        Confirm(tr("移除 WebDAV 账号？", "Remove WebDAV account?"),
            tr("本机将忘记账号和备份密码，云端文件会保留。", "Forget these credentials and the backup password on this device. Server files are kept."),
            { remove = false }, tr("移除", "Remove"), forget)
    }
    Section(tr("WebDAV 账号", "WebDAV account"))
    kit.Panel {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            DavInput(tr("WebDAV 目录地址", "WebDAV directory URL"), url, busy, KeyboardType.Uri) {
                // Never reuse a saved login with a different endpoint.
                if (it != url) password = ""
                url = it
            }
            DavInput(tr("用户名", "Username"), user, busy, KeyboardType.Text) { user = it }
            DavInput(tr("登录密码", "Login password"), password, busy, KeyboardType.Password) { password = it }
        }
    }
    Section(tr("备份加密", "Backup encryption"))
    kit.Panel {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            DavInput(tr("备份密码", "Backup password"), passphrase, busy, KeyboardType.Password) { passphrase = it }
            kit.Label(tr("另设至少 8 位的备份密码，换机恢复时需要。请自行保管，忘记后无法找回。",
                "Use a separate backup password of at least 8 characters. You’ll need it on a new phone. Lost passwords cannot be recovered."),
                size = 13, color = colors.muted)
        }
    }
    if (failure != null) kit.Label(failure, Modifier.padding(horizontal = 12.dp), color = colors.error, size = 14)
    if (busy) kit.Progress(modifier = Modifier.fillMaxWidth())
    kit.Action(tr("测试并保存", "Test and save"), Modifier.fillMaxWidth(),
        enabled = !busy && url.isNotBlank() && user.isNotBlank() && password.isNotEmpty() && passphrase.isNotEmpty(),
        primary = true) {
        save(DavAccount(url.trim(), user.trim(), password, passphrase))
    }
    if (current != null) kit.Panel {
        kit.CommandRow(tr("移除账号", "Remove account"), enabled = !busy, destructive = true) { remove = true }
    }
}

@Composable private fun DavInput(title: String, value: String, busy: Boolean, type: KeyboardType, update: (String) -> Unit) {
    val secret = type == KeyboardType.Password
    Column(Modifier.fillMaxWidth().background(colors.cardHigh, RoundedCornerShape(16.dp))
        .padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        kit.Label(title, size = 13, color = colors.muted)
        BasicTextField(value, { if (it.length <= 2048 && it.none(Char::isISOControl)) update(it) },
            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 26.dp).semantics { contentDescription = title },
            enabled = !busy, singleLine = true,
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false),
            cursorBrush = SolidColor(colors.primary), textStyle = TextStyle(fontSize = 16.sp, color = colors.text))
    }
}
