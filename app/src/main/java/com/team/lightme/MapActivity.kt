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

// 메인 지도 화면
// - SC-01 가로등 위치 확인 : 공공데이터 가로등 마커 + 상세 카드
// - SC-02 어두울 가능성이 있는 구간 확인 : 가로등 밀도로 어두운 곳(그림자)·밝은 곳(노란빛) 표시
// - SC-05 다른 사용자의 제보 확인 : 제보 마커 + 상세 카드
class MapActivity : AppCompatActivity() {

    companion object {
        // 화면보다 몇 배 넓게 가로등·밝기를 미리 불러올지
        // (클수록 지도를 움직여도 다시 그리는 일이 줄지만, 한 번 계산할 때 오래 걸림)
        private const val PREFETCH = 3.0
        // 가로등 고장 신고 전화번호 (120 다산콜센터)
        private const val REPAIR_PHONE = "tel:120"
    }

    private lateinit var binding: ActivityMapBinding
    private var kakaoMap: KakaoMap? = null
    private var meLabel: Label? = null

    // 공공데이터 가로등: 지도 중심 주변만 DB에서 불러와 표시
    private var lamps: List<Lamp> = emptyList()
    private val lampLabels = HashMap<String, Label>()    // 가로등 id → 지도 마커
    private var lampLayer: LabelLayer? = null
    private val shadePolygons = mutableListOf<Polygon>() // 지금 깔려 있는 밝기 폴리곤
    private var loadedCenter: LatLng? = null             // 마지막으로 불러온 영역의 중심
    private var loadedZoom = -1
    private var loadSeq = 0                              // 늦게 끝난 옛 계산 결과는 버리려고 쓰는 번호
    private var zoomHintShown = false
    private var lastCenter = LatLng.from(MapConfig.START_LAT, MapConfig.START_LNG)
    private var lastZoom = 16

    // 제보 마커(SC-05)
    private var reports: List<Report> = emptyList()
    private val reportLabels = mutableListOf<Label>()
    private var selectedReportId: String? = null

    // 위치 권한 요청 (Activity Result API - RequestMultiplePermissions)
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

        // 처음 시작 위치 = 내 위치. 위치 권한이 있으면 마지막으로 알려진 위치로 지도를 시작하고,
        // 권한이 없거나 위치를 모르면 기본 위치(동대문구)로 시작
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

        // 버튼 클릭 이벤트 처리기 등록 (SAM 기법 - 람다 함수)
        binding.buttonMyLocation.setOnClickListener { requestMyLocation() }

        binding.buttonReport.setOnClickListener {
            // 제보 위치 선택 화면도 지금 보고 있는 곳에서 시작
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

    // 지도 시작 (startPos = 처음 보여줄 중심)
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
                // 지도를 움직이고 멈출 때마다 그 주변 가로등을 다시 불러옴
                map.setOnCameraMoveEndListener { _, cameraPosition, _ ->
                    loadLamps(cameraPosition.position, cameraPosition.zoomLevel)
                }
                // 마커를 누르면 상세 카드 표시
                map.setOnLabelClickListener { _, _, label -> onLabelClicked(label) }
                loadLamps(startPos, 16)
                loadReports()
                requestMyLocation()
            }

            // 처음 보여줄 지도 중심과 확대 수준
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
        loadReports() // 제보 등록 후 돌아오면 새 제보가 바로 보이도록
    }

    override fun onPause() {
        super.onPause()
        binding.mapView.pause()
    }

    // ---------- SC-01, SC-02 : 가로등 + 밝기 표시 ----------
    // DB 조회와 밝기 계산은 시간이 걸리므로 별도 스레드에서 하고, 그리기는 화면(메인) 스레드에서 함
    // 줌 레벨에 맞춰 조회 범위를 넓힘 (줌이 1 작아질 때마다 화면 범위가 2배)
    // 너무 멀리서 보면(줌 14 미만) 가로등이 수천 개라 표시하지 않고 안내만 함
    // 화면보다 PREFETCH배 넓게 미리 불러 두고, 그 범위를 꽤 벗어났거나 줌이 바뀌었을 때만 다시 불러옴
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
        val screenLat = 0.006 * scale // 화면 절반 크기 (대략)
        val screenLng = 0.008 * scale

        // 아직 미리 불러온 범위 안이면 그대로 둠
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
        val zoomScale = if (scale > 1.0) scale else 1.0 // 줌 아웃할수록 칸과 빛 범위를 키움
        val currentReports = reports

        Thread {
            // 밝기 계산은 가장자리도 정확하도록 조금 더 넓게 조회
            val margin = (3 * 30.0 + 64.0) * zoomScale / 111_320.0
            val found = lampDb.findAround(
                center.latitude, center.longitude,
                halfLat + margin, halfLng + margin, 30000
            )
            val shade = DarkOverlay.compute(
                found, currentReports,
                center.latitude, center.longitude, halfLat, halfLng, zoomScale
            )
            // 마커는 미리 불러온 범위 안의 것만 (최대 3000개)
            val visible = found.filter {
                Math.abs(it.lat - center.latitude) <= halfLat && Math.abs(it.lng - center.longitude) <= halfLng
            }.take(3000)

            runOnUiThread {
                if (seq != loadSeq) return@runOnUiThread // 그 사이 더 새로운 요청이 있었으면 버림
                showShade(shade)
                showLamps(visible)
            }
        }.start()
    }

    // 밝기 표시: 어두운 영역(겹침 없는 조각들) + 밝은 곳 노란 원(겹치며 진해짐)
    private fun showShade(shade: ShadeResult) {
        val layer = kakaoMap?.shapeManager?.layer ?: return
        // 새 폴리곤을 먼저 그린 뒤 옛 폴리곤을 지움 → 지우고 다시 그리는 사이의 깜빡임 방지
        val old = shadePolygons.toList()
        shadePolygons.clear()

        // 어두운 영역: 단계마다 폴리곤 하나에 조각을 모두 담음 → 같은 단계 안에서는 색이 일정
        for (band in shade.bands) {
            if (band.pieces.isEmpty()) continue
            val options = PolygonOptions.from(MapPoints.fromLatLng(band.pieces[0]), band.color)
            for (i in 1 until band.pieces.size) {
                options.addPolygon(MapPoints.fromLatLng(band.pieces[i]), band.color)
            }
            val polygon = layer.addPolygon(options)
            if (polygon != null) shadePolygons.add(polygon)
        }

        // 노란 원: 꼭짓점 24개짜리 다각형 (시계 방향, 첫 점 = 끝 점)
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

    // 가로등 마커 표시 (고장 가로등은 다른 아이콘)
    private fun showLamps(list: List<Lamp>) {
        val map = kakaoMap ?: return
        val manager = map.labelManager ?: return

        // 가로등 전용 레이어: 경쟁(CompetitionType.None)을 꺼서 마커가 겹쳐도 숨겨지지 않게 함
        if (lampLayer == null) {
            val options = LabelLayerOptions.from("lamps")
                .setCompetitionType(CompetitionType.None)
                .setClickable(true)
            lampLayer = manager.addLayer(options)
        }
        val layer = lampLayer ?: return
        lamps = list

        // 이미 있는 마커는 그대로 두고, 범위를 벗어난 것만 지우고 새로 들어온 것만 추가 (깜빡임 방지)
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

    // 마커를 누르면 상세 정보 카드 표시 (제보 마커 id는 "RPT-"로 시작)
    private fun onLabelClicked(label: Label): Boolean {
        val id = label.labelId
        if (id.startsWith("RPT-")) return showReportInfo(id.removePrefix("RPT-"))

        val lamp = lamps.find { it.id == id } ?: return false
        binding.buttonDeleteReport.visibility = View.GONE
        binding.imageReportPhoto.visibility = View.GONE
        binding.buttonCallRepair.visibility = View.VISIBLE // 가로등에서만 고장 신고 전화 버튼
        binding.textLampId.text = lamp.name
        binding.textLampStatus.setText(if (lamp.broken) R.string.lm_lamp_broken else R.string.lm_lamp_normal)
        binding.textLampAddress.text = lamp.address
        binding.textLampYear.text = lamp.info
        binding.cardInfo.visibility = View.VISIBLE
        return true
    }

    // 가로등 고장 신고 전화 : 암시적 인텐트로 전화 앱을 실행 (번호만 입력된 상태)
    private fun callRepair() {
        try {
            val intent = Intent(Intent.ACTION_DIAL, Uri.parse(REPAIR_PHONE))
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(baseContext, "실행할 수 있는 전화 앱이 없습니다.", Toast.LENGTH_SHORT).show()
        }
    }

    // ---------- 내 위치 ----------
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

    // 현재 위치로 카메라 이동 + 내 위치 마커 표시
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

    // ---------- SC-05: 다른 사용자의 제보 확인 ----------
    // firestore에서 DarkReports 컬렉션의 모든 문서를 가져와서 지도에 마커로 표시
    private fun loadReports() {
        db.collection(Report.COLLECTION)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .get()
            .addOnSuccessListener { snapshot ->
                val list = mutableListOf<Report>()
                for (document in snapshot) {
                    val report = document.toObject(Report::class.java)
                    report.id = document.id // 문서 id를 넣어 둠 (삭제할 때 사용)
                    list.add(report)
                }
                reports = list
                showReports()
                loadLamps(lastCenter, lastZoom, true) // 제보가 바뀌면 밝기 분석도 다시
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

        // 내가 올린 제보만 삭제 가능
        selectedReportId = r.id
        val myUid = auth.currentUser?.uid
        binding.buttonDeleteReport.visibility = if (r.userId == myUid) View.VISIBLE else View.GONE
        showReportPhoto(r.photoUrl)
        binding.cardInfo.visibility = View.VISIBLE
        return true
    }

    // 내가 올린 제보 삭제 (확인 대화상자를 띄운 뒤 Firestore 문서 삭제)
    private fun confirmDeleteReport() {
        val id = selectedReportId ?: return
        AlertDialog.Builder(this)
            .setMessage(R.string.lm_delete_confirm)
            .setPositiveButton(R.string.lm_btn_delete_report) { _, _ -> deleteReport(id) }
            .setNegativeButton(R.string.lm_btn_close, null)
            .show()
    }

    private fun deleteReport(id: String) {
        // 화면에서는 먼저 지우고(서버 응답이 늦어도 바로 반영), 실패하면 다시 불러옴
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
                loadReports() // 실패했으니 서버 상태로 되돌림
            }
    }

    // 로그아웃: 로그인 정보를 지우고 로그인 화면으로 이동 (이전 화면들은 모두 닫음)
    private fun logout() {
        auth.signOut()
        Toast.makeText(baseContext, R.string.lm_logout_done, Toast.LENGTH_SHORT).show()
        val intent = Intent(this, MainActivity::class.java)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        startActivity(intent)
    }

    // 제보 사진 표시: 저장된 문자열(Base64)을 이미지로 되돌려서 카드에 보여줌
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
