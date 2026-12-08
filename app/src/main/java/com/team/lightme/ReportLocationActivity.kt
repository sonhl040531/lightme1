package com.team.lightme

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.kakao.vectormap.KakaoMap
import com.kakao.vectormap.KakaoMapReadyCallback
import com.kakao.vectormap.LatLng
import com.kakao.vectormap.MapLifeCycleCallback
import com.kakao.vectormap.label.Label
import com.kakao.vectormap.label.LabelOptions
import com.kakao.vectormap.label.LabelStyle
import com.kakao.vectormap.label.LabelStyles
import com.team.lightme.ReportContract.EXTRA_LAT
import com.team.lightme.ReportContract.EXTRA_LNG
import com.team.lightme.ReportContract.EXTRA_RETURN_RESULT
import com.team.lightme.databinding.ActivityReportLocationBinding

class ReportLocationActivity : AppCompatActivity() {

    private lateinit var binding: ActivityReportLocationBinding
    private var selected: LatLng? = null
    private var selectedLabel: Label? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityReportLocationBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val startLat = intent.getDoubleExtra(EXTRA_LAT, MapConfig.START_LAT)
        val startLng = intent.getDoubleExtra(EXTRA_LNG, MapConfig.START_LNG)

        binding.mapView.start(object : MapLifeCycleCallback() {
            override fun onMapDestroy() {}
            override fun onMapError(error: Exception) {
                Toast.makeText(baseContext, R.string.lm_map_error, Toast.LENGTH_LONG).show()
            }
        }, object : KakaoMapReadyCallback() {
            override fun onMapReady(map: KakaoMap) {
                map.setOnMapClickListener { _, position, _, _ -> selectPosition(map, position) }
            }

            override fun getPosition(): LatLng = LatLng.from(startLat, startLng)
            override fun getZoomLevel(): Int = 17
        })

        binding.textBack.setOnClickListener { finish() }

        binding.buttonNext.setOnClickListener {
            val pos = selected
            if (pos == null) {
                Toast.makeText(baseContext, R.string.lm_select_location, Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }

            if (intent.getBooleanExtra(EXTRA_RETURN_RESULT, false)) {
                val result = Intent()
                result.putExtra(EXTRA_LAT, pos.latitude)
                result.putExtra(EXTRA_LNG, pos.longitude)
                setResult(RESULT_OK, result)
                finish()
            } else {
                val next = Intent(this, ReportContentActivity::class.java)
                next.putExtra(EXTRA_LAT, pos.latitude)
                next.putExtra(EXTRA_LNG, pos.longitude)
                startActivity(next)
            }
        }
    }

    private fun selectPosition(map: KakaoMap, position: LatLng) {
        val manager = map.labelManager ?: return
        val layer = manager.layer ?: return

        selectedLabel?.let { layer.remove(it) }
        val style = manager.addLabelStyles(LabelStyles.from(LabelStyle.from(R.drawable.marker_report)))
        selectedLabel = layer.addLabel(LabelOptions.from(position).setStyles(style))
        selected = position

        binding.textSelected.setText(R.string.lm_address_loading)
        AddressHelper.find(this, position.latitude, position.longitude) { address ->
            if (selected != position) return@find
            binding.textSelected.text = address
                ?: getString(R.string.lm_coord_format, position.latitude, position.longitude)
        }
    }

    override fun onResume() {
        super.onResume()
        binding.mapView.resume()
    }

    override fun onPause() {
        super.onPause()
        binding.mapView.pause()
    }
}
