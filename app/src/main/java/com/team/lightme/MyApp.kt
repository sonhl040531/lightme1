package com.team.lightme

import android.app.Application
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.kakao.vectormap.KakaoMapSdk

class MyApp : Application() {
    companion object {
        lateinit var auth: FirebaseAuth
        lateinit var db: FirebaseFirestore
        lateinit var lampDb: LampDb
    }

    override fun onCreate() {
        super.onCreate()
        KakaoMapSdk.init(this, getString(R.string.kakao_native_app_key))

        auth = FirebaseAuth.getInstance()
        auth.useAppLanguage()

        db = FirebaseFirestore.getInstance()

        lampDb = LampDb(this)
    }
}
