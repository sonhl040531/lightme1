package com.team.lightme

import com.kakao.vectormap.LatLng
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor

// 같은 진하기로 칠할 영역 하나 (여러 조각으로 이루어짐, 조각끼리는 겹치지 않음)
data class ShadeBand(
    val color: Int,
    val pieces: List<List<LatLng>> // 조각마다 꼭짓점 목록 (시계 방향, 첫 점 = 끝 점)
)

// 밝은 곳에 깔리는 반투명 노란 원 (중심, 반지름(m), 색)
data class ShadeCircle(
    val lat: Double,
    val lng: Double,
    val radiusM: Double,
    val color: Int
)

// 분석 결과: 어두운 영역(등고선 조각) + 밝은 곳 노란 원
data class ShadeResult(
    val bands: List<ShadeBand>,
    val glows: List<ShadeCircle>
)

// 어두울 가능성 분석 (SC-02)
// - 어두운 곳: 등고선처럼 경계를 따서 한 가지 색으로 칠함 → 겹쳐도 진해지지 않음
// - 밝은 곳: 노란 원을 겹쳐 그림 → 가로등이 모일수록 겹쳐서 자연스럽게 진해짐
// 1. 가로등 하나하나가 주변을 비춘다고 보고, 거리가 멀어질수록 빛이 부드럽게 줄어들게 계산 (가우시안)
// 2. 25m 간격 격자점마다 밝기를 구하고, "밝기 < 기준값"인 영역의 경계를 등고선처럼 부드럽게 잘라냄
//    (마칭 스퀘어: 격자 칸의 꼭짓점 밝기로 경계가 지나는 위치를 보간)
// 3. 한 영역은 겹치지 않는 조각들로 채우므로 같은 영역 안에서는 색이 일정함
// 4. 기준값을 여러 단계로 두어(1.0 / 0.6 / 0.3) 가로등에서 멀수록 한 단계씩 어두워짐
// 5. 어두운 길 제보가 있는 곳은 밝기를 깎아서 더 어둡게
object DarkOverlay {

    private const val BASE_SPACING_M = 25.0
    private const val BASE_SIGMA_M = 30.0

    private const val DARK_RGB = 0x101828   // 그림자 색 (짙은 남색)
    private const val LIGHT_RGB = 0xFFD54F  // 밝은 곳 색 (노랑)

    // 어두운 영역: (기준값, 투명도 0~255). 밝기가 기준값보다 낮은 곳을 한 가지 색으로 칠함
    // 단계를 더 넣고 싶으면 예: Pair(0.4, 40) 를 추가 (단계끼리는 겹쳐서 진해짐)
    private val DARK_BANDS = listOf(
        Pair(0.8, 90)
    )

    // 밝은 곳 노란 원
    private const val GLOW_SPACING_M = 40.0
    private const val GLOW_RADIUS_RATIO = 1.6
    private val GLOW_OVERLAP = Math.PI * GLOW_RADIUS_RATIO * GLOW_RADIUS_RATIO

    fun compute(
        lamps: List<Lamp>,
        reports: List<Report>,
        centerLat: Double,
        centerLng: Double,
        halfLat: Double,
        halfLng: Double,
        zoomScale: Double // 줌 아웃 배율 (1 = 기본)
    ): ShadeResult {
        val spacing = BASE_SPACING_M * zoomScale
        val sigma = BASE_SIGMA_M * zoomScale
        val mLat = 111_320.0
        val mLng = 111_320.0 * cos(Math.toRadians(centerLat))
        val stepLat = spacing / mLat
        val stepLng = spacing / mLng
        val south = centerLat - halfLat
        val west = centerLng - halfLng
        val rows = (2 * halfLat / stepLat).toInt() + 1 // 칸 수 (격자점은 +1)
        val cols = (2 * halfLng / stepLng).toInt() + 1

        // 가로등을 격자 칸별로 미리 나눠 둠 (가까운 것만 계산하려고)
        val buckets = HashMap<Long, MutableList<Lamp>>()
        lamps.filter { !it.broken }.forEach { lamp ->
            val r = floor((lamp.lat - south) / stepLat).toLong()
            val c = floor((lamp.lng - west) / stepLng).toLong()
            buckets.getOrPut(r * 100_000 + c) { mutableListOf() }.add(lamp)
        }
        val reach = ceil(3 * sigma / spacing).toInt()
        val twoSigma2 = 2 * sigma * sigma

        // (lat, lng) 지점의 밝기 값
        fun lightAt(lat: Double, lng: Double): Double {
            val br = floor((lat - south) / stepLat).toInt()
            val bc = floor((lng - west) / stepLng).toInt()
            var light = 0.0
            for (dr in -reach..reach) for (dc in -reach..reach) {
                val list = buckets[(br + dr).toLong() * 100_000 + (bc + dc)] ?: continue
                for (lamp in list) {
                    val dy = (lamp.lat - lat) * mLat
                    val dx = (lamp.lng - lng) * mLng
                    light += exp(-(dx * dx + dy * dy) / twoSigma2)
                }
            }
            light /= zoomScale * zoomScale // 줌 아웃 시 넓어진 빛 범위 보정
            for (rp in reports) {
                val dy = (rp.latitude - lat) * mLat
                val dx = (rp.longitude - lng) * mLng
                light -= exp(-(dx * dx + dy * dy) / twoSigma2) // 제보 = 어둡다는 신호
            }
            return light
        }

        // 격자점마다 밝기 값
        val v = Array(rows + 1) { r -> DoubleArray(cols + 1) { c -> lightAt(south + r * stepLat, west + c * stepLng) } }

        fun point(r: Double, c: Double) = LatLng.from(south + r * stepLat, west + c * stepLng)

        val result = mutableListOf<ShadeBand>()
        for ((threshold, alpha) in DARK_BANDS) {
            fun inside(x: Double) = x < threshold
            val pieces = mutableListOf<List<LatLng>>()

            for (r in 0 until rows) {
                var runStart = -1 // 칸 전체가 안쪽인 칸들은 가로로 이어 붙여 하나의 사각형으로
                for (c in 0..cols) {
                    // 칸의 네 꼭짓점 (시계 방향: 왼쪽 위 → 오른쪽 위 → 오른쪽 아래 → 왼쪽 아래)
                    val corners = if (c < cols) listOf(
                        Pair(r + 1, c), Pair(r + 1, c + 1), Pair(r, c + 1), Pair(r, c)
                    ) else emptyList()
                    val vals = corners.map { v[it.first][it.second] }
                    val ins = vals.map { inside(it) }
                    val full = c < cols && ins.all { it }

                    if (full) {
                        if (runStart < 0) runStart = c
                        continue
                    }
                    if (runStart >= 0) {
                        pieces.add(closed(listOf(
                            point(r + 1.0, runStart.toDouble()), point(r + 1.0, c.toDouble()),
                            point(r.toDouble(), c.toDouble()), point(r.toDouble(), runStart.toDouble())
                        )))
                        runStart = -1
                    }
                    if (c == cols || ins.none { it }) continue

                    // 경계가 지나는 칸: 안쪽 꼭짓점 + 경계와 변이 만나는 점(보간)으로 조각을 만듦
                    val pts = mutableListOf<LatLng>()
                    for (i in 0 until 4) {
                        val j = (i + 1) % 4
                        val (r1, c1) = corners[i]
                        val (r2, c2) = corners[j]
                        if (ins[i]) pts.add(point(r1.toDouble(), c1.toDouble()))
                        if (ins[i] != ins[j]) {
                            val t = (threshold - vals[i]) / (vals[j] - vals[i])
                            pts.add(point(r1 + (r2 - r1) * t, c1 + (c2 - c1) * t))
                        }
                    }
                    if (pts.size >= 3) pieces.add(closed(pts))
                }
            }
            if (pieces.isNotEmpty()) {
                result.add(ShadeBand((alpha shl 24) or DARK_RGB, pieces))
            }
        }

        // 밝은 곳: 40m 간격 점 중 밝기 1.5 이상인 곳에 노란 원
        val glowSpacing = GLOW_SPACING_M * zoomScale
        val glowRadius = glowSpacing * GLOW_RADIUS_RATIO
        val gStepLat = glowSpacing / mLat
        val gStepLng = glowSpacing / mLng
        val glows = mutableListOf<ShadeCircle>()
        for (r in 0..(2 * halfLat / gStepLat).toInt()) {
            val lat = south + (r + 0.5) * gStepLat
            for (c in 0..(2 * halfLng / gStepLng).toInt()) {
                val lng = west + (c + 0.5) * gStepLng
                val light = lightAt(lat, lng)
                if (light < 1.5) continue
                val target = minOf(0.30, (light - 1.5) * 0.15)
                // 원 여러 개가 겹쳐서 target 진하기가 되도록 원 하나는 더 옅게
                val each = 1 - Math.pow(1 - target, 1 / GLOW_OVERLAP)
                val a = Math.round(each * 255).toInt()
                if (a < 4) continue
                glows.add(ShadeCircle(lat, lng, glowRadius, (a shl 24) or LIGHT_RGB))
            }
        }
        return ShadeResult(result, glows)
    }

    // 카카오맵 폴리곤은 첫 점과 끝 점이 같아야 함
    private fun closed(points: List<LatLng>): List<LatLng> = points + points.first()
}
