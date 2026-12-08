package com.team.lightme

import android.content.Context
import android.location.Geocoder
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.Locale

object AddressHelper {

    fun find(context: Context, lat: Double, lng: Double, onResult: (String?) -> Unit) {
        val handler = Handler(Looper.getMainLooper())
        Thread {
            var text: String? = null
            try {
                val geocoder = Geocoder(context, Locale.KOREA)
                @Suppress("DEPRECATION")
                val list = geocoder.getFromLocation(lat, lng, 1)
                if (list != null && list.isNotEmpty()) {
                    text = list[0].getAddressLine(0)?.removePrefix("대한민국")?.trim()
                }
            } catch (e: Exception) {
                Log.d("address", "주소 변환 실패: ${e.message}")
            }
            handler.post { onResult(text) }
        }.start()
    }
}
