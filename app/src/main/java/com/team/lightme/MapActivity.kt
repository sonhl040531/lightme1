package com.team.lightme

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.util.Log
import android.view.View
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.firebase.firestore.Query
import com.kakao.vectormap.KakaoMap
import com.kakao.vectormap.KakaoMapReadyCallback
import com.kakao.vectormap.LatLng
import com.kakao.vectormap.MapLifeCycleCallback
import com.kakao.vectormap.camera.CameraUpdateFactory
import com.kakao.vectormap.label.CompetitionType
import com.kakao.vectormap.label.Label
import com.kakao.vectormap.label.LabelLayer
import com.kakao.vectormap.label.LabelLayerOptions
import com.kakao.vectormap.label.LabelOptions
import com.kakao.vectormap.label.LabelStyle
import com.kakao.vectormap.label.LabelStyles
import com.kakao.vectormap.shape.MapPoints
import com.kakao.vectormap.shape.Polygon
import com.kakao.vectormap.shape.PolygonOptions
import com.team.lightme.MyApp.Companion.auth
import com.team.lightme.MyApp.Companion.db
import com.team.lightme.MyApp.Companion.lampDb
import com.team.lightme.ReportContract.EXTRA_LAT
import com.team.lightme.ReportContract.EXTRA_LNG
import com.team.lightme.databinding.ActivityMapBinding

class MapActivity : AppCompatActivity() {

    companion object {
        private const val PREFETCH = 3.0
        private const val REPAIR_PHONE = "tel:120"
    }

    private lateinit var binding: ActivityMapBinding
    private var kakaoMap: KakaoMap? = null
    private var meLabel: Label? = null

    private var lamps: List<Lamp> = emptyList()
    private val lampLabels = HashMap<String, Label>()
    private var lampLayer: LabelLayer? = null
    private val shadePolygons = mutableListOf<Polygon>()
    private var loadedCenter: LatLng? = null
    private var loadedZoom = -1
    private var loadSeq = 0
    private var zoomHintShown = false
    private var lastCenter = LatLng.from(MapConfig.START_LAT, MapConfig.START_LNG)
    private var lastZoom = 16

    private var reports: List<Report> = emptyList()
    private val reportLabels = mutableListOf<Label>()
    private var selectedReportId: String? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        if (result.values.any { it }) {
            showMyLocation()
        } else {
            Toast.makeText(baseContext, R.string.lm_location_denied, Toast.LENGTH_LONG).show()
        }
    }

    @SuppressLint("MissingPermission")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMapBinding.inflate(layoutInflater)
        setContentView(binding.root)

        if (hasLocationPermission()) {
            LocationServices.getFusedLocationProviderClient(this).lastLocation
                .addOnCompleteListener { task ->
                    val loc = if (task.isSuccessful) task.result else null
                    if (loc != null) {
                        startMap(LatLng.from(loc.latitude, loc.longitude))
                    } else {
                        startMap(LatLng.from(MapConfig.START_LAT, MapConfig.START_LNG))
                    }
                }
        } else {
            startMap(LatLng.from(MapConfig.START_LAT, MapConfig.START_LNG))
        }

        binding.buttonMyLocation.setOnClickListener { requestMyLocation() }

        binding.buttonReport.setOnClickListener {
            val intent = Intent(this, ReportLocationActivity::class.java)
            intent.putExtra(EXTRA_LAT, lastCenter.latitude)
            intent.putExtra(EXTRA_LNG, lastCenter.longitude)
            startActivity(intent)
        }

        binding.buttonLogout.setOnClickListener { logout() }

        binding.buttonDeleteReport.setOnClickListener { confirmDeleteReport() }

        binding.buttonCallRepair.setOnClickListener { callRepair() }

        binding.buttonCloseInfo.setOnClickListener {
            binding.cardInfo.visibility = View.GONE
        }
    }

    private fun startMap(startPos: LatLng) {
        binding.mapView.start(object : MapLifeCycleCallback() {
            override fun onMapDestroy() {
                Log.d("map", "onMapDestroy")
            }

            override fun onMapError(error: Exception) {
                Log.d("map", "지도 오류: ${error.message}")
                Toast.makeText(baseContext, R.string.lm_map_error, Toast.LENGTH_LONG).show()
            }
        }, object : KakaoMapReadyCallback() {
            override fun onMapReady(map: KakaoMap) {
                kakaoMap = map
                map.setOnCameraMoveEndListener { _, cameraPosition, _ ->
                    loadLamps(cameraPosition.position, cameraPosition.zoomLevel)
                }
                map.setOnLabelClickListener { _, _, label -> onLabelClicked(label) }
                loadLamps(startPos, 16)
                loadReports()
                requestMyLocation()
            }

            override fun getPosition(): LatLng = startPos
            override fun getZoomLevel(): Int = 16
        })
    }

    private fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this, Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    override fun onResume() {
        super.onResume()
        binding.mapView.resume()
        loadReports()
    }

    override fun onPause() {
        super.onPause()
        binding.mapView.pause()
    }

    private fun loadLamps(center: LatLng, zoom: Int, force: Boolean = false) {
        lastCenter = center
        lastZoom = zoom
        if (zoom < 14) {
            loadedZoom = zoom
            loadedCenter = null
            showLamps(emptyList())
            showShade(ShadeResult(emptyList(), emptyList()))
            if (!zoomHintShown) {
                zoomHintShown = true
                Toast.makeText(baseContext, R.string.lm_zoom_in_hint, Toast.LENGTH_SHORT).show()
            }
            return
        }
        var scale = Math.pow(2.0, (16 - zoom).toDouble())
        if (scale < 0.5) scale = 0.5
        if (scale > 4.0) scale = 4.0
        val screenLat = 0.006 * scale
        val screenLng = 0.008 * scale

        val prev = loadedCenter
        if (!force && prev != null && zoom == loadedZoom) {
            val movedLat = Math.abs(center.latitude - prev.latitude)
            val movedLng = Math.abs(center.longitude - prev.longitude)
            if (movedLat < screenLat * (PREFETCH - 1.5) && movedLng < screenLng * (PREFETCH - 1.5)) return
        }

        loadedCenter = center
        loadedZoom = zoom
        loadSeq++
        val seq = loadSeq
        val halfLat = screenLat * PREFETCH
        val halfLng = screenLng * PREFETCH
        val zoomScale = if (scale > 1.0) scale else 1.0
        val currentReports = reports

        Thread {
            val margin = (3 * 30.0 + 64.0) * zoomScale / 111_320.0
            val found = lampDb.findAround(
                center.latitude, center.longitude,
                halfLat + margin, halfLng + margin, 30000
            )
            val shade = DarkOverlay.compute(
                found, currentReports,
                center.latitude, center.longitude, halfLat, halfLng, zoomScale
            )
            val visible = found.filter {
                Math.abs(it.lat - center.latitude) <= halfLat && Math.abs(it.lng - center.longitude) <= halfLng
            }.take(3000)

            runOnUiThread {
                if (seq != loadSeq) return@runOnUiThread
                showShade(shade)
                showLamps(visible)
            }
        }.start()
    }

    private fun showShade(shade: ShadeResult) {
        val layer = kakaoMap?.shapeManager?.layer ?: return
        val old = shadePolygons.toList()
        shadePolygons.clear()

        for (band in shade.bands) {
            if (band.pieces.isEmpty()) continue
            val options = PolygonOptions.from(MapPoints.fromLatLng(band.pieces[0]), band.color)
            for (i in 1 until band.pieces.size) {
                options.addPolygon(MapPoints.fromLatLng(band.pieces[i]), band.color)
            }
            val polygon = layer.addPolygon(options)
            if (polygon != null) shadePolygons.add(polygon)
        }

        for (c in shade.glows) {
            val dLat = c.radiusM / 111_320.0
            val dLng = c.radiusM / (111_320.0 * Math.cos(Math.toRadians(c.lat)))
            val points = mutableListOf<LatLng>()
            for (k in 0..24) {
                val t = -2 * Math.PI * k / 24
                points.add(LatLng.from(c.lat + dLat * Math.sin(t), c.lng + dLng * Math.cos(t)))
            }
            val polygon = layer.addPolygon(PolygonOptions.from(MapPoints.fromLatLng(points), c.color))
            if (polygon != null) shadePolygons.add(polygon)
        }

        for (p in old) layer.remove(p)
    }

    private fun showLamps(list: List<Lamp>) {
        val map = kakaoMap ?: return
        val manager = map.labelManager ?: return

        if (lampLayer == null) {
            val options = LabelLayerOptions.from("lamps")
                .setCompetitionType(CompetitionType.None)
                .setClickable(true)
            lampLayer = manager.addLayer(options)
        }
        val layer = lampLayer ?: return
        lamps = list

        val newIds = HashSet<String>()
        for (lamp in list) newIds.add(lamp.id)
        val removeIds = lampLabels.keys.filter { it !in newIds }
        for (id in removeIds) {
            val label = lampLabels.remove(id)
            if (label != null) layer.remove(label)
        }

        val normal = manager.addLabelStyles(LabelStyles.from(LabelStyle.from(R.drawable.marker_lamp)))
        val broken = manager.addLabelStyles(LabelStyles.from(LabelStyle.from(R.drawable.marker_lamp_broken)))
        for (lamp in list) {
            if (lampLabels.containsKey(lamp.id)) continue
            val label = layer.addLabel(
                LabelOptions.from(lamp.id, LatLng.from(lamp.lat, lamp.lng))
                    .setStyles(if (lamp.broken) broken else normal)
                    .setClickable(true)
            )
            if (label != null) lampLabels[lamp.id] = label
        }
    }

    private fun onLabelClicked(label: Label): Boolean {
        val id = label.labelId
        if (id.startsWith("RPT-")) return showReportInfo(id.removePrefix("RPT-"))

        val lamp = lamps.find { it.id == id } ?: return false
        binding.buttonDeleteReport.visibility = View.GONE
        binding.imageReportPhoto.visibility = View.GONE
        binding.buttonCallRepair.visibility = View.VISIBLE
        binding.textLampId.text = lamp.name
        binding.textLampStatus.setText(if (lamp.broken) R.string.lm_lamp_broken else R.string.lm_lamp_normal)
        binding.textLampAddress.text = lamp.address
        binding.textLampYear.text = lamp.info
        binding.cardInfo.visibility = View.VISIBLE
        return true
    }

    private fun callRepair() {
        try {
            val intent = Intent(Intent.ACTION_DIAL, Uri.parse(REPAIR_PHONE))
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(baseContext, "실행할 수 있는 전화 앱이 없습니다.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun requestMyLocation() {
        if (hasLocationPermission()) {
            showMyLocation()
        } else {
            permissionLauncher.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION
                )
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun showMyLocation() {
        val map = kakaoMap ?: return
        val manager = map.labelManager ?: return
        val layer = manager.layer ?: return

        LocationServices.getFusedLocationProviderClient(this)
            .getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
            .addOnSuccessListener { location ->
                if (location == null) {
                    Toast.makeText(baseContext, R.string.lm_location_fail, Toast.LENGTH_LONG).show()
                    return@addOnSuccessListener
                }
                val pos = LatLng.from(location.latitude, location.longitude)
                meLabel?.let { layer.remove(it) }
                val style = manager.addLabelStyles(LabelStyles.from(LabelStyle.from(R.drawable.marker_me)))
                meLabel = layer.addLabel(LabelOptions.from(pos).setStyles(style))
                map.moveCamera(CameraUpdateFactory.newCenterPosition(pos, 17))
            }
            .addOnFailureListener {
                Log.d("map", "위치 실패: ${it.message}")
                Toast.makeText(baseContext, R.string.lm_location_fail, Toast.LENGTH_LONG).show()
            }
    }

    private fun loadReports() {
        db.collection(Report.COLLECTION)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .get()
            .addOnSuccessListener { snapshot ->
                val list = mutableListOf<Report>()
                for (document in snapshot) {
                    val report = document.toObject(Report::class.java)
                    report.id = document.id
                    list.add(report)
                }
                reports = list
                showReports()
                loadLamps(lastCenter, lastZoom, true)
            }
            .addOnFailureListener { Log.d("report", "제보 불러오기 실패: ${it.message}") }
    }

    private fun showReports() {
        val map = kakaoMap ?: return
        val manager = map.labelManager ?: return
        val layer = manager.layer ?: return
        for (label in reportLabels) layer.remove(label)
        reportLabels.clear()

        val style = manager.addLabelStyles(LabelStyles.from(LabelStyle.from(R.drawable.marker_report)))
        for (r in reports) {
            val label = layer.addLabel(
                LabelOptions.from("RPT-${r.id}", LatLng.from(r.latitude, r.longitude))
                    .setStyles(style)
                    .setClickable(true)
            )
            if (label != null) reportLabels.add(label)
        }
    }

    private fun showReportInfo(reportId: String): Boolean {
        val r = reports.find { it.id == reportId } ?: return false
        binding.textLampId.setText(R.string.lm_report_marker_title)
        binding.textLampStatus.text = r.content
        binding.textLampAddress.text =
            if (r.address.isNotEmpty()) r.address else getString(R.string.lm_coord_format, r.latitude, r.longitude)
        binding.textLampYear.text = "처리 상태: ${r.status}"
        binding.buttonCallRepair.visibility = View.GONE

        selectedReportId = r.id
        val myUid = auth.currentUser?.uid
        binding.buttonDeleteReport.visibility = if (r.userId == myUid) View.VISIBLE else View.GONE
        showReportPhoto(r.photoUrl)
        binding.cardInfo.visibility = View.VISIBLE
        return true
    }

    private fun confirmDeleteReport() {
        val id = selectedReportId ?: return
        AlertDialog.Builder(this)
            .setMessage(R.string.lm_delete_confirm)
            .setPositiveButton(R.string.lm_btn_delete_report) { _, _ -> deleteReport(id) }
            .setNegativeButton(R.string.lm_btn_close, null)
            .show()
    }

    private fun deleteReport(id: String) {
        reports = reports.filter { it.id != id }
        showReports()
        binding.cardInfo.visibility = View.GONE
        selectedReportId = null

        db.collection(Report.COLLECTION).document(id)
            .delete()
            .addOnSuccessListener {
                Toast.makeText(baseContext, R.string.lm_delete_done, Toast.LENGTH_SHORT).show()
            }
            .addOnFailureListener { error ->
                Toast.makeText(baseContext, "삭제 실패: ${error.message}", Toast.LENGTH_LONG).show()
                loadReports()
            }
    }

    private fun logout() {
        auth.signOut()
        Toast.makeText(baseContext, R.string.lm_logout_done, Toast.LENGTH_SHORT).show()
        val intent = Intent(this, MainActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        startActivity(intent)
    }

    private fun showReportPhoto(photo: String?) {
        val view = binding.imageReportPhoto
        if (photo.isNullOrEmpty()) {
            view.visibility = View.GONE
            return
        }
        try {
            val bytes = Base64.decode(photo.substringAfter("base64,"), Base64.DEFAULT)
            val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            if (bitmap == null) {
                view.visibility = View.GONE
            } else {
                view.setImageBitmap(bitmap)
                view.visibility = View.VISIBLE
            }
        } catch (e: Exception) {
            Log.d("report", "사진 표시 실패: ${e.message}")
            view.visibility = View.GONE
        }
    }
}
