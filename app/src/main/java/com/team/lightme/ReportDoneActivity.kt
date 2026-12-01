package com.team.lightme

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.team.lightme.ReportContract.EXTRA_ADDRESS
import com.team.lightme.ReportContract.EXTRA_CONTENT
import com.team.lightme.ReportContract.EXTRA_LAT
import com.team.lightme.ReportContract.EXTRA_LNG
import com.team.lightme.databinding.ActivityReportDoneBinding

// 제보 완료 화면
class ReportDoneActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val binding = ActivityReportDoneBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val lat = intent.getDoubleExtra(EXTRA_LAT, 0.0)
        val lng = intent.getDoubleExtra(EXTRA_LNG, 0.0)
        val content = intent.getStringExtra(EXTRA_CONTENT) ?: ""
        val address = intent.getStringExtra(EXTRA_ADDRESS) ?: ""
        binding.textLocation.text =
            if (address.isNotEmpty()) address else getString(R.string.lm_coord_format, lat, lng)
        binding.textContent.text = content

        // 확인: 지도 화면으로 돌아가며 사이에 쌓인 화면 정리
        binding.buttonOk.setOnClickListener {
            val back = Intent(this, MapActivity::class.java)
            back.flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            startActivity(back)
            finish()
        }
    }
}
