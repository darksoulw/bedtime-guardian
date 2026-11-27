package com.bedtimeguardian.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bedtimeguardian.ui.theme.NightBackground
import com.bedtimeguardian.ui.theme.NightTextMuted

@Composable
fun PrivacyScreen(onBack: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(NightBackground)
            .verticalScroll(rememberScrollState()),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onBack) { Text("返回") }
            Text("隐私说明", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
        }

        Column(modifier = Modifier.padding(20.dp)) {
            Section(
                "我们读取什么",
                "早睡守卫只读取“当前前台应用的包名”，用于判断你打开的是不是被锁定的应用。不读取应用内的内容，不截屏，不读取通知内容，不记录你的输入。",
            )
            Section(
                "数据存在哪里",
                "所有计划、拦截记录、提醒记录与健康检查都只保存在本机 SQLite 与本地设置中。应用不声明 INTERNET 权限，不包含任何网络请求路径。",
            )
            Section(
                "我们不会做什么",
                "不收集通讯录、短信、位置、设备标识或使用时长报告；不导出、不分享、不上传任何数据；不接入统计、广告或崩溃上报 SDK。",
            )
            Section(
                "卸载与清除",
                "卸载应用会清空全部数据，且无法恢复；在设置中也可以手动清除本地记录（承诺执行期间不可用）。",
            )
            Section(
                "系统级逃生通道",
                "你始终可以通过撤销权限、强行停止应用或卸载来结束守护。这些行为会留下记录，并在次日如实告知。早睡守卫不能阻止这些操作，也不会假装能阻止。",
            )
            Section(
                "能力边界",
                "早睡守卫在锁定时段内让受管应用在 1 秒内被全屏遮挡，但不能真正卸载或停止其他应用，也无法覆盖通知栏、系统权限弹窗或阻止卸载。产品承诺口径是：1 秒内挡住，挡不住会告诉你。",
            )
        }
    }
}

@Composable
private fun Section(title: String, body: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.padding(top = 16.dp),
    )
    Text(
        body,
        style = MaterialTheme.typography.bodyMedium,
        color = NightTextMuted,
        modifier = Modifier.padding(top = 6.dp),
    )
}
