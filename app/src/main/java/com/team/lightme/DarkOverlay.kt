package com.team.lightme

import com.kakao.vectormap.LatLng
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor

data class ShadeBand(
    val color: Int,
    val pieces: List<List<LatLng>>
)

data class ShadeCircle(
    val lat: Double,
    val lng: Double,
    val radiusM: Double,
    val color: Int
)

data class ShadeResult(
    val bands: List<ShadeBand>,
    val glows: List<ShadeCircle>
)

object DarkOverlay {

    private const val BASE_SPACING_M = 25.0
    private const val BASE_SIGMA_M = 30.0

    private const val DARK_RGB = 0x101828
    private const val LIGHT_RGB = 0xFFD54F

    private val DARK_BANDS = listOf(
        Pair(0.8, 90)
    )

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
        zoomScale: Double
    ): ShadeResult {
        val spacing = BASE_SPACING_M * zoomScale
        val sigma = BASE_SIGMA_M * zoomScale
        val mLat = 111_320.0
        val mLng = 111_320.0 * cos(Math.toRadians(centerLat))
        val stepLat = spacing / mLat
        val stepLng = spacing / mLng
        val south = centerLat - halfLat
        val west = centerLng - halfLng
        val rows = (2 * halfLat / stepLat).toInt() + 1
        val cols = (2 * halfLng / stepLng).toInt() + 1

        val buckets = HashMap<Long, MutableList<Lamp>>()
        lamps.filter { !it.broken }.forEach { lamp ->
            val r = floor((lamp.lat - south) / stepLat).toLong()
            val c = floor((lamp.lng - west) / stepLng).toLong()
            buckets.getOrPut(r * 100_000 + c) { mutableListOf() }.add(lamp)
        }
        val reach = ceil(3 * sigma / spacing).toInt()
        val twoSigma2 = 2 * sigma * sigma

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
            light /= zoomScale * zoomScale
            for (rp in reports) {
                val dy = (rp.latitude - lat) * mLat
                val dx = (rp.longitude - lng) * mLng
                light -= exp(-(dx * dx + dy * dy) / twoSigma2)
            }
            return light
        }

        val v = Array(rows + 1) { r -> DoubleArray(cols + 1) { c -> lightAt(south + r * stepLat, west + c * stepLng) } }

        fun point(r: Double, c: Double) = LatLng.from(south + r * stepLat, west + c * stepLng)

        val result = mutableListOf<ShadeBand>()
        for ((threshold, alpha) in DARK_BANDS) {
            fun inside(x: Double) = x < threshold
            val pieces = mutableListOf<List<LatLng>>()

            for (r in 0 until rows) {
                var runStart = -1
                for (c in 0..cols) {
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
                val each = 1 - Math.pow(1 - target, 1 / GLOW_OVERLAP)
                val a = Math.round(each * 255).toInt()
                if (a < 4) continue
                glows.add(ShadeCircle(lat, lng, glowRadius, (a shl 24) or LIGHT_RGB))
            }
        }
        return ShadeResult(result, glows)
    }

    private fun closed(points: List<LatLng>): List<LatLng> = points + points.first()
}
