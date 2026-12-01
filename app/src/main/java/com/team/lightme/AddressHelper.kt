package com.team.lightme

import android.content.Context
import android.location.Geocoder
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.Locale

// 위도·경도 → 한국어 주소 (역지오코딩). 안드로이드 기본 Geocoder 사용, API 키 불필요
object AddressHelper {

    // 주소 찾기는 네트워크를 쓰므로 별도 스레드에서 하고, 결과는 화면(메인) 스레드에서 람다로 돌려줌
    // 주소를 못 찾으면 null
    fun find(context: Context, lat: Double, lng: Double, onResult: (String?) -> Unit) {
        val handler = Handler(Looper.getMainLooper())
        Thread {
            var text: String? = null
            try {
                val geocoder = Geocoder(context, Locale.KOREA)
                @Suppress("DEPRECATION")
                val list = geocoder.getFromLocation(lat, lng, 1)
                if (list != null && list.isNotEmpty()) {
                    // "대한민국 경기도 고양시 ..." → "경기도 고양시 ..."
                    text = list[0].getAddressLine(0)?.removePrefix("대한민국")?.trim()
                }
            } catch (e: Exception) {
                Log.d("address", "주소 변환 실패: ${e.message}")
            }
            handler.post { onResult(text) }
        }.start()
    }
}
