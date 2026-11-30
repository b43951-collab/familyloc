package com.myfamily.locshare.location

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import com.google.android.gms.location.ActivityRecognition
import com.google.android.gms.location.ActivityRecognitionResult
import com.google.android.gms.location.DetectedActivity
import com.myfamily.locshare.data.DiagLog
import com.myfamily.locshare.util.Perms
import kotlinx.coroutines.flow.MutableStateFlow

/** 구글 활동인식: 정지/걷기/차량을 폰 센서로 판단 (GPS 속도보다 실내에서 훨씬 정확) */
object ActivityMonitor {
    @Volatile var type = -1
    @Volatile var conf = 0
    @Volatile private var at = 0L
    @Volatile private var started = false

    /** 활동이 바뀔 때마다 증가 → 서비스가 위치 요청을 다시 계산 */
    val changes = MutableStateFlow(0)

    private fun fresh() = at > 0L && SystemClock.elapsedRealtime() - at < 5 * 60_000L

    fun isStill() = fresh() && conf >= 60 && type == DetectedActivity.STILL

    fun isMoving() = fresh() && conf >= 60 && (
        type == DetectedActivity.IN_VEHICLE || type == DetectedActivity.ON_BICYCLE ||
            type == DetectedActivity.ON_FOOT || type == DetectedActivity.WALKING ||
            type == DetectedActivity.RUNNING
        )

    fun name(t: Int) = when (t) {
        DetectedActivity.STILL -> "정지"
        DetectedActivity.IN_VEHICLE -> "차량"
        DetectedActivity.ON_BICYCLE -> "자전거"
        DetectedActivity.ON_FOOT, DetectedActivity.WALKING -> "걷기"
        DetectedActivity.RUNNING -> "달리기"
        DetectedActivity.TILTING -> "기울임"
        else -> "알 수 없음"
    }

    fun update(t: Int, c: Int) {
        val changed = t != type
        type = t
        conf = c
        at = SystemClock.elapsedRealtime()
        if (changed) {
            DiagLog.log("활동 감지: ${name(t)} ($c%)")
            changes.value = changes.value + 1
        }
    }

    fun start(ctx: Context) {
        if (started || !Perms.activity(ctx)) return
        try {
            val i = Intent(ctx, ActivityReceiver::class.java)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pi = PendingIntent.getBroadcast(ctx.applicationContext, 7, i, flags)
            ActivityRecognition.getClient(ctx.applicationContext)
                .requestActivityUpdates(30_000L, pi)
                .addOnSuccessListener { DiagLog.log("활동인식 시작") }
                .addOnFailureListener { DiagLog.log("⚠ 활동인식 실패: ${it.message}") }
            started = true
        } catch (e: Exception) {
            DiagLog.log("⚠ 활동인식 오류: ${e.message}")
        }
    }
}

class ActivityReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (!ActivityRecognitionResult.hasResult(intent)) return
        val a = ActivityRecognitionResult.extractResult(intent)?.mostProbableActivity ?: return
        ActivityMonitor.update(a.type, a.confidence)
    }
}
