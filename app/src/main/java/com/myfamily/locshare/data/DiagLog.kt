package com.myfamily.locshare.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** 진단 로그: 위치 수신·도착/출발 판정·알림 표시를 시각과 함께 폰 안에 저장 (설정 > 진단 로그에서 확인) */
object DiagLog {
    private var file: File? = null
    private val lock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var count = 0
    private val lastAt = HashMap<String, Long>()
    private val fmt = SimpleDateFormat("MM/dd HH:mm:ss", Locale.KOREA)

    fun init(ctx: Context) {
        if (file == null) file = File(ctx.applicationContext.filesDir, "diag.log")
    }

    fun log(msg: String) {
        val f = file ?: return
        val line = synchronized(fmt) { fmt.format(Date()) } + "  " + msg
        scope.launch {
            synchronized(lock) {
                try {
                    f.appendText(line + "\n")
                    if (++count % 200 == 0) trim(f)
                } catch (_: Exception) {
                }
            }
        }
    }

    /** 같은 key는 minGapMs 안에 한 번만 남긴다 (너무 자주 나오는 줄 방지) */
    fun logEvery(key: String, minGapMs: Long, msg: String) {
        val now = System.currentTimeMillis()
        synchronized(lastAt) {
            if (now - (lastAt[key] ?: 0L) < minGapMs) return
            lastAt[key] = now
        }
        log(msg)
    }

    private fun trim(f: File) {
        val lines = f.readLines()
        if (lines.size > 4000) f.writeText(lines.takeLast(3000).joinToString("\n") + "\n")
    }

    /** 최신이 위로 */
    fun read(max: Int = 500): List<String> = synchronized(lock) {
        val f = file ?: return emptyList()
        try {
            if (!f.exists()) emptyList() else f.readLines().takeLast(max).reversed()
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun clear() {
        synchronized(lock) {
            try { file?.writeText("") } catch (_: Exception) {}
        }
    }
}
