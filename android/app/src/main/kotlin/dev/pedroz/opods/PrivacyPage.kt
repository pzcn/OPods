package dev.pedroz.opods

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun Screen.PrivacyPage() {
    kit.Panel {
        PolicyText(
            tr(
                "OPods 由 pzcn 维护，无需注册账号。耳机档案、设置和健康记录保存在本机的应用私有空间，不会自动上传给开发者。应用不含广告或第三方行为分析工具。",
                "OPods is maintained by pzcn. No account is required. Earbud profiles, settings and health records stay in private app storage on this device unless you export or back them up. OPods includes no ads or third-party analytics.",
            ),
            updated = tr("更新于 2026 年 12 月 27 日", "Updated December 27, 2026"),
        )
    }

    PolicySection(
        tr("蓝牙与后台运行", "Bluetooth and background activity"),
        tr(
            "为识别和控制耳机，OPods 通过蓝牙权限读取已配对设备的名称、地址和类型，记录耳机型号、固件、功能和电量。使用多设备连接时，还会读取耳机返回的其他设备名称、地址和连接状态，方便你切换设备。",
            "To identify and control your earbuds, OPods uses Bluetooth permission to read paired device names, addresses and types. It records the earbud model, firmware, features and battery levels. Multipoint uses names, addresses and connection states reported by the earbuds so you can switch devices.",
        ),
        tr(
            "打开「耳机信息」时，OPods 可读取耳机返回的序列号、生产日期、电压、温度及耳间信号强度。这些信息只在该页面临时使用，不写入备份或协议日志。",
            "Opening Earbud information can retrieve serial numbers, production dates, voltage, temperature and inter-earbud signal strength. These details are used temporarily on that page and excluded from backups and protocol logs.",
        ),
        tr(
            "OPods 会读取手机品牌和系统版本，适配连接和通知功能。授权后台伴随并开启自动连接后，已授权的耳机连接时，系统可唤醒 OPods 同步状态。关闭自动连接后，打开应用时仍可能同步耳机状态。",
            "OPods checks the phone brand and Android version to adapt connection and notification features. With companion access granted and auto-connect enabled, Android can wake OPods to sync status when any associated earbuds connect. Even with auto-connect off, opening the app can trigger a sync.",
        ),
        tr(
            "通知、桌面小组件和快捷磁贴可能显示耳机名称、电量或提醒。你可以在系统通知设置中限制锁屏显示。",
            "Notifications, widgets and Quick Settings tiles may show earbud names, battery levels or alerts. Android notification settings control lock screen visibility.",
        ),
    )
    PolicySection(
        tr("听音、姿态与个性化音频", "Listening, posture and personal audio"),
        tr(
            "听音统计根据播放、通话和音频输出状态，记录使用时长和系统音量。只有「随声波动」动效需要录音权限，用来在前台分析系统播放的声音频谱。这两项功能都不会录制麦克风声音、通话或播放内容。",
            "Listening history uses playback, call and audio output status to log duration and system volume. Only the Sound waves effect needs recording permission to analyze the frequency spectrum of system audio in the foreground. Neither feature records the microphone, calls or playback.",
        ),
        tr(
            "开启姿态监测或进行活动度检测后，OPods 会记录不同姿态的时长或颈部活动角度。黄金听感使用听力测试和耳道扫描结果生成音频档案。健康和听力数据属于敏感信息，请谨慎分享。",
            "Posture monitoring records time spent in each posture. Mobility assessments save neck movement angles. Golden Sound uses hearing test and ear canal scan results to build an audio profile. Health and hearing information is sensitive. Share it with care.",
        ),
        tr(
            "写入新记录时，应用清理超过 30 天的听音和姿态统计、超过 7 天的电量采样。每副耳机最多保留最近 60 次活动度评估和 20 个黄金听感档案。",
            "As new entries are written, OPods removes listening and posture statistics older than 30 days and battery readings older than 7 days. Each pair of earbuds keeps up to 60 recent mobility assessments and 20 Golden Sound profiles.",
        ),
    )
    PolicySection(
        tr("联网与资源下载", "Network requests and downloads"),
        tr(
            "应用启动时默认检查耳机型号库更新。获取耳机图片、模型、白噪音和提示音主题时，OPods 会按需访问 OPPO、一加、HeyTap 及其资源服务器。图片也可来自你指定的图源。自动获取图片和手势播放白噪音也可能在后台触发下载。",
            "By default, OPods checks for device catalog updates at startup. Artwork, models, white noise and prompt tone themes may be fetched from OPPO, OnePlus, HeyTap or their content providers. Artwork may also come from your custom source. Automatic artwork downloads and gesture playback can trigger background requests.",
        ),
        tr(
            "服务方可以看到 IP 地址、请求时间和资源路径。请求可包含平台、版本、耳机型号代码、颜色和语言，不包含蓝牙地址、健康记录或录音。要关闭自动同步或自动获取图片，可在「关于」连续点击版本号 7 次进入「调试设置」。",
            "Providers can see your IP address, request time and resource path. Requests may include platform, version, model code, color and language. They exclude Bluetooth addresses, health records and audio recordings. Tap the version in About seven times to open Debug settings and turn off automatic catalog sync or artwork downloads.",
        ),
    )
    PolicySection(
        tr("特权模式", "Privileged access"),
        tr(
            "开启「同步耳机信息到系统」后，OPods 通过 Shizuku 在本机蓝牙服务中标记分体耳机，同步左右耳和充电盒的电量、充电状态、设备图、品牌、型号和固件版本，并回读核对。缩略图仅供具备蓝牙特权的系统组件读取。同步不会上传这些信息。关闭后停止更新，系统可能保留已写入的信息。",
            "When you enable Sync earbuds with Android, OPods uses Shizuku to mark the paired earbuds as a set and share battery levels, charging status, artwork, brand, model and firmware with Android’s Bluetooth service. OPods checks the values locally. Only components with privileged Bluetooth access can read the thumbnails. Sync does not upload this data. Android may keep the last values after you turn sync off.",
        ),
        tr(
            "开启「系统耳机控制」后，OPods 会在本机蓝牙服务中登记控制入口，供系统设置读取耳机状态并发送你选择的指令。OPods 在本机记录已登记的设备地址，用于关闭功能时撤回入口。若授权失效，将在授权恢复后重试。",
            "With Earbud controls in Settings enabled, OPods registers a local Bluetooth service entry so Android Settings can display earbud status and send your commands. OPods stores the registered device addresses locally to remove its entries when you turn the feature off. If access expires, removal resumes when access returns.",
        ),
        tr(
            "OPods 优先通过已授权的 Shizuku 读取当前耳机的蓝牙音频参数，其次使用这副耳机的后台伴随授权。只有你点「应用」或开启「重连时自动应用」后，OPods 才会请求更改编码参数。偏好按耳机地址保存在本机，不随备份导出。",
            "OPods reads Bluetooth audio settings for the selected earbuds through an authorized Shizuku session or, if unavailable, their companion association. OPods requests changes only when you tap Apply or enable Apply on reconnect. Preferences are stored locally by Bluetooth address and excluded from exports.",
        ),
        tr(
            "通过 Shizuku 或 Root 授权并开启遥控拍照后，OPods 在本机核对相机占用状态和前台应用包名。仅在手机解锁且相机位于前台时，耳机的拍照指令才会触发模拟快门。OPods 不保存前台应用记录，不读取照片。授权设置不随备份恢复。",
            "When you authorize Shizuku or root and enable camera control, OPods checks camera availability and the foreground app’s package name locally. An earbud shutter request sends a camera key only while the phone is unlocked and a camera app is in front. OPods does not store foreground app history or read photos. Backups exclude access settings.",
        ),
        tr(
            "开启自动切换游戏音效后，OPods 会在耳机连接且手机解锁时通过 Shizuku 或 Root 核对前台应用，不保存或上传使用记录。关闭该选项即可停止。撤销授权请在 Shizuku 或 Root 管理器中操作。",
            "With automatic game sound enabled, OPods checks the foreground app through Shizuku or root while connected and unlocked. App usage is never logged or uploaded. Turn the option off to stop, or revoke access in Shizuku or your root manager.",
        ),
    )
    PolicySection(
        tr("备份与恢复", "Backup and restore"),
        tr(
            "你主动创建的备份包含设置、耳机名称和蓝牙地址、个性化音频档案、健康及电量记录。备份不含系统蓝牙配对密钥、WebDAV 凭据或导入的音频文件。",
            "Backups you create include settings, earbud names and Bluetooth addresses, personal audio profiles, health records and battery history. They exclude system Bluetooth pairing keys, WebDAV credentials and imported audio files.",
        ),
        tr(
            "本地备份文件未加密。请妥善保管。如果在系统文件选择器中选择云盘，该服务商会收到文件。",
            "Local backup files are unencrypted. Keep them private. Choosing a cloud drive in the system file picker sends the file to that provider.",
        ),
        tr(
            "使用 WebDAV 时，OPods 通过 HTTPS 登录你指定的服务器，验证连接或管理文件。上传前，应用用独立的备份密码在本机加密文件。服务器可见账号和文件名，收不到备份密码。服务器配置和密码在本机加密保存。",
            "WebDAV connects to your chosen server over HTTPS to test sign-in or manage files. OPods encrypts each backup locally with a separate backup password before upload. The server sees your account and file names but never receives the backup password. Server settings and passwords are encrypted on this device.",
        ),
    )
    PolicySection(
        tr("管理和删除数据", "Manage and delete your data"),
        tr(
            "你可以在系统应用设置中撤回权限。关闭「附近设备」会影响耳机识别和控制，关闭录音权限只影响音频动效。撤回权限不会删除已有记录。",
            "Revoke permissions in Android app settings. Disabling Nearby devices affects earbud detection and control. Disabling recording permission only affects the audio visualization. Revoking a permission keeps existing records.",
        ),
        tr(
            "在「听音健康」可清除听音记录，在「颈椎健康」可关闭实时姿态监测。耳机档案和续航模型会保留到你删除为止。在「我的耳机」点编辑并移除耳机，可删除这副耳机的本机档案、健康和电量记录并解除后台伴随。系统蓝牙配对和耳机内的档案需另行清除。",
            "Clear listening history in Listening health or turn off live tracking in Neck health. Earbud profiles and battery life models remain until deleted. In My earbuds, tap Edit and remove a pair to delete its local profiles, health and battery history and end its companion association. Clear system pairing and profiles on the earbuds separately.",
        ),
        tr(
            "导入白噪音时，应用会在本机保存一份副本，你可以在白噪音页面删除。清除应用存储或卸载可删除应用内数据。已导出的文件请到保存位置删除。WebDAV 文件可在「备份与恢复 → 云端备份」中删除，移除账号会保留服务器上的文件。",
            "Imported audio is copied into the app. Delete the copy in White noise. Clearing app storage or uninstalling removes the app’s local data. Delete exports where you saved them. Delete WebDAV files under Backup and restore → Cloud backups. Removing the account leaves server files intact.",
        ),
    )
    Section(tr("诊断与联系", "Diagnostics and contact"))
    kit.Panel {
        PolicyText(
            tr(
                "诊断报告仅在你选择复制或导出时写入剪贴板或指定文件。报告可能含设备标识、固件信息和蓝牙通信片段，分享前请检查并遮盖敏感内容。",
                "Diagnostics are copied to the clipboard or exported to a file only when you choose. Reports may include device identifiers, firmware details and Bluetooth message fragments. Review and redact them before sharing.",
            ),
            tr(
                "点击外部链接后，目标网站按其隐私政策处理访问数据。如需咨询隐私问题或申请查阅、更正、删除数据，可通过下方链接联系维护者。GitHub 讨论公开可见，请勿发布个人信息、日志、备份或密码。",
                "External sites handle visits under their own privacy policies. For privacy questions or requests to access, correct or delete data, contact the maintainer below. GitHub issues are public. Do not post personal information, logs, backups or passwords.",
            ),
        )
        kit.Divider()
        kit.Link(
            tr("联系维护者", "Contact the maintainer"),
            "github.com/$PROJECT_ISSUES",
            icon = R.drawable.ic_control_chat,
        ) { command("openGitHub", "url" to "https://github.com/$PROJECT_ISSUES") }
    }
}

@Composable
private fun PolicySection(title: String, vararg paragraphs: String) {
    Section(title)
    kit.Panel { PolicyText(*paragraphs) }
}

@Composable
private fun PolicyText(vararg paragraphs: String, updated: String? = null) {
    SelectionContainer {
        Column(
            Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (updated != null) kit.Label(updated, size = 13, color = colors.muted)
            val body = TextStyle(color = colors.text, fontSize = 15.sp, lineHeight = 23.sp)
            paragraphs.forEach { BasicText(it, style = body) }
        }
    }
}
