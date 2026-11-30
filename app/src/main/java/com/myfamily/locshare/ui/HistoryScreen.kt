package com.myfamily.locshare.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myfamily.locshare.data.FamilyRepository
import com.myfamily.locshare.data.TrackPoint
import com.myfamily.locshare.util.Fmt
import com.myfamily.locshare.util.Geo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import java.util.Calendar

private fun bounds(range: Int): Pair<Long, Long> {
    val c = Calendar.getInstance()
    c.set(Calendar.HOUR_OF_DAY, 0)
    c.set(Calendar.MINUTE, 0)
    c.set(Calendar.SECOND, 0)
    c.set(Calendar.MILLISECOND, 0)
    val todayStart = c.timeInMillis
    val day = 24L * 3600L * 1000L
    return when (range) {
        0 -> todayStart to Long.MAX_VALUE
        1 -> (todayStart - day) to todayStart
        else -> (todayStart - 6 * day) to Long.MAX_VALUE
    }
}

/** 한 번의 이동(여정). 움직임이 5분 이상 멈추면 끝난 것으로 본다. */
private data class Trip(val start: Long, val end: Long, val distM: Double)

private fun computeTrips(track: List<TrackPoint>): List<Trip> {
    val out = ArrayList<Trip>()
    var startT = -1L
    var dist = 0.0
    var lastMoveT = 0L
    fun close() {
        if (startT >= 0 && dist >= 100.0 && lastMoveT - startT >= 60_000L) out.add(Trip(startT, lastMoveT, dist))
        startT = -1L
        dist = 0.0
    }
    for (i in 1 until track.size) {
        val a = track[i - 1]
        val b = track[i]
        val dt = (b.t - a.t) / 1000.0
        if (dt <= 0.0) continue
        val d = Geo.distM(a.lat, a.lng, b.lat, b.lng)
        val moving = dt <= 600.0 && d >= 15.0 && d / dt >= 0.7
        if (moving) {
            if (startT < 0) {
                startT = a.t
                dist = 0.0
            }
            dist += d
            lastMoveT = b.t
        } else if (startT >= 0 && b.t - lastMoveT >= 5 * 60_000L) {
            close()
        }
    }
    close()
    return out.reversed() // 최근 여정이 위로
}

private fun totalDistance(track: List<TrackPoint>): Double {
    var sum = 0.0
    for (i in 1 until track.size) {
        sum += Geo.distM(track[i - 1].lat, track[i - 1].lng, track[i].lat, track[i].lng)
    }
    return sum
}

/** 기록 공백: 점과 점 사이가 20분 넘게 비어 있는 구간. 위치를 못 받았다는 뜻 (정지 중에도 10분마다 점이 남아요). */
private data class Gap(val from: Long, val to: Long)

private const val GAP_MS = 20 * 60_000L

private fun computeGaps(track: List<TrackPoint>, winFrom: Long, winTo: Long): List<Gap> {
    if (winTo <= winFrom) return emptyList()
    if (track.isEmpty()) return if (winTo - winFrom > GAP_MS) listOf(Gap(winFrom, winTo)) else emptyList()
    val out = ArrayList<Gap>()
    if (track.first().t - winFrom > GAP_MS) out.add(Gap(winFrom, track.first().t))
    for (i in 1 until track.size) {
        if (track[i].t - track[i - 1].t > GAP_MS) out.add(Gap(track[i - 1].t, track[i].t))
    }
    if (winTo - track.last().t > GAP_MS) out.add(Gap(track.last().t, winTo))
    return out
}

private fun slotText(v: Float): String {
    val m = (v * 30).toInt()
    return String.format(java.util.Locale.US, "%02d:%02d", m / 60, m % 60)
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun HistoryScreen(repo: FamilyRepository) {
    val members by repo.members.collectAsState()
    val places by repo.places.collectAsState()
    val labels = listOf("오늘", "어제", "최근 7일")
    var range by rememberSaveable { mutableStateOf(0) }
    var reload by rememberSaveable { mutableStateOf(0) }

    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val me = members.firstOrNull { it.isMe }
    val sel = members.firstOrNull { it.id == selectedId } ?: me
    val viewingMe = sel == null || sel.isMe
    val selKey = sel?.id ?: ""

    val trackState by produceState<List<TrackPoint>?>(initialValue = null, range, reload, selKey) {
        val (from, to) = bounds(range)
        value = null
        value = if (viewingMe) {
            withContext(Dispatchers.IO) { repo.history(from, to) }
        } else {
            suspendCancellableCoroutine { cont ->
                repo.loadFamilyHistory(selKey, from, to) { if (cont.isActive) cont.resume(it) }
            }
        }
    }

    val loaded = trackState != null
    val rawTrack = trackState ?: emptyList()

    // 시간대 선택 (오늘/어제만): 30분 단위 0~48칸
    var slotStart by rememberSaveable(range) { mutableStateOf(0f) }
    var slotEnd by rememberSaveable(range) { mutableStateOf(48f) }
    var timeOpen by rememberSaveable { mutableStateOf(false) }
    val dayMode = range != 2
    val rFrom = bounds(range).first
    val nowMs = System.currentTimeMillis()
    val winFrom = if (dayMode) rFrom + (slotStart * 1_800_000L).toLong() else rFrom
    val winTo = if (dayMode) minOf(rFrom + (slotEnd * 1_800_000L).toLong(), nowMs) else nowMs
    val track = remember(rawTrack, winFrom, winTo) { rawTrack.filter { it.t in winFrom..winTo } }
    val gaps = remember(track, winFrom, winTo, loaded) { if (loaded) computeGaps(track, winFrom, winTo) else emptyList() }
    var gapOpen by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            labels.forEachIndexed { i, l ->
                FilterChip(selected = range == i, onClick = { range = i }, label = { Text(l) })
            }
            TextButton(onClick = { reload++ }) { Text("새로고침") }
        }

        if (members.size > 1) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                members.forEach { m ->
                    FilterChip(
                        selected = m.id == sel?.id,
                        onClick = { selectedId = m.id },
                        label = { Text(if (m.isMe) "나" else m.name) },
                    )
                }
            }
        }

        val trips = remember(track) { computeTrips(track) }
        var expanded by rememberSaveable { mutableStateOf(false) }
        Card(
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 12.dp, top = 4.dp)
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                if (dayMode) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "시간대 ${slotText(slotStart)} ~ ${slotText(slotEnd)}",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { timeOpen = !timeOpen }) {
                            Text(if (timeOpen) "접기 ▴" else "조정 ▾", fontSize = 13.sp)
                        }
                    }
                    if (timeOpen) {
                        androidx.compose.material3.RangeSlider(
                            value = slotStart..slotEnd,
                            onValueChange = { slotStart = it.start; slotEnd = it.endInclusive },
                            valueRange = 0f..48f,
                            steps = 47,
                        )
                    }
                }
                if (loaded) {
                    if (gaps.isEmpty()) {
                        if (rawTrack.isNotEmpty()) Text("✅ 이 시간대 기록 공백 없음", fontSize = 12.sp, color = Color(0xFF2E7D32))
                    } else {
                        val totalMin = gaps.sumOf { it.to - it.from } / 60_000L
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                "⚠ 기록 공백 ${gaps.size}건 (합계 ${totalMin / 60}시간 ${totalMin % 60}분)",
                                fontSize = 12.sp,
                                color = Color(0xFFD32F2F),
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { gapOpen = !gapOpen }) { Text(if (gapOpen) "접기 ▴" else "보기 ▾", fontSize = 13.sp) }
                        }
                        if (gapOpen) {
                            Column(Modifier.heightIn(max = 110.dp).verticalScroll(rememberScrollState())) {
                                gaps.forEach { g ->
                                    val mins = (g.to - g.from) / 60_000L
                                    Text(
                                        "${Fmt.dateTime(g.from)} ~ ${Fmt.hm(g.to)}  위치 기록 없음 (${mins / 60}시간 ${mins % 60}분)",
                                        fontSize = 12.sp,
                                        modifier = Modifier.padding(vertical = 2.dp),
                                    )
                                }
                            }
                        }
                    }
                }
                if (!loaded) {
                    Text("불러오는 중…", fontSize = 12.sp, color = Color.Gray)
                } else if (track.isEmpty()) {
                    Text(
                        if (rawTrack.isNotEmpty()) "이 시간대에는 기록이 없어요."
                        else if (viewingMe) "이 기간에 기록이 없어요. 위치 공유를 켜고 조금 움직이면 쌓여요."
                        else "기록이 없어요. 상대 폰이 최신 버전이고 위치 공유가 켜져 있어야 쌓여요. (최근 7일 보관)",
                        fontSize = 12.sp,
                        color = Color.Gray,
                    )
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            (if (viewingMe) "나" else "${sel?.name}") +
                                " · ${Fmt.distance(totalDistance(track))} · 기록 ${track.size}개",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            modifier = Modifier.weight(1f),
                        )
                        if (trips.isNotEmpty()) {
                            TextButton(onClick = { expanded = !expanded }) {
                                Text(if (expanded) "여정 접기 ▴" else "여정 ${trips.size}건 ▾", fontSize = 13.sp)
                            }
                        }
                    }
                    Text(
                        "${Fmt.dateTime(track.first().t)} → ${Fmt.dateTime(track.last().t)}",
                        fontSize = 11.sp,
                        color = Color.Gray,
                    )
                    if (expanded) {
                        Column(
                            Modifier
                                .heightIn(max = 130.dp)
                                .verticalScroll(rememberScrollState())
                        ) {
                            trips.take(15).forEach { t ->
                                val mins = ((t.end - t.start) / 60_000L).coerceAtLeast(1L)
                                val speed = t.distM / ((t.end - t.start) / 1000.0)
                                Text(
                                    "${if (speed >= 4.0) "🚗" else "🚶"}  ${Fmt.dateTime(t.start)} ~ ${Fmt.hm(t.end)} (${mins}분) · ${Fmt.distance(t.distM)}",
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(vertical = 2.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        Box(
            Modifier
                .weight(1f)
                .padding(top = 4.dp)
        ) {
            FamilyMapView(
                modifier = Modifier.fillMaxSize(),
                members = members.filter { it.id == sel?.id },
                places = places,
                track = track,
                fitTrack = true,
            )
        }
    }
}
