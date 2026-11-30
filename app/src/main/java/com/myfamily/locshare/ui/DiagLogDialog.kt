package com.myfamily.locshare.ui

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.myfamily.locshare.data.DiagLog

/** 진단 로그 화면: 최근 기록을 최신순으로 보여주고, 복사/지우기 */
@Composable
fun DiagLogDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    var lines by remember { mutableStateOf(DiagLog.read(500)) }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = Color.White) {
            Column(Modifier.padding(12.dp)) {
                Text("진단 로그 (최신이 위)", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(
                    "위치 수신, 도착/출발 판정, 알림 표시가 시각과 함께 남아요. 문제가 생기면 복사해서 보내 주세요.",
                    fontSize = 12.sp,
                    color = Color.Gray,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton(onClick = { lines = DiagLog.read(500) }) { Text("새로고침") }
                    OutlinedButton(onClick = {
                        clip.setText(AnnotatedString(lines.joinToString("\n")))
                        Toast.makeText(ctx, "복사했어요", Toast.LENGTH_SHORT).show()
                    }) { Text("복사") }
                    OutlinedButton(onClick = { DiagLog.clear(); lines = emptyList() }) { Text("지우기") }
                    Button(onClick = onClose) { Text("닫기") }
                }
                if (lines.isEmpty()) {
                    Text("아직 기록이 없어요.", color = Color.Gray, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
                }
                LazyColumn(Modifier.weight(1f).padding(top = 6.dp)) {
                    items(lines) { l ->
                        Text(
                            l,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = if (l.contains("⚠")) Color(0xFFD32F2F) else Color(0xFF212121),
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }
}
