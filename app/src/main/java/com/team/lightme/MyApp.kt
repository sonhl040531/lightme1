package com.team.lightme

import android.app.Application
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.kakao.vectormap.KakaoMapSdk

// 앱 전체에서 같이 쓰는 객체들을 한 곳에서 만들어 둠
// 다른 클래스에서는 MyApp.auth, MyApp.db, MyApp.lampDb 로 바로 사용
class MyApp : Application() {
    companion object {
        lateinit var auth: FirebaseAuth      // 사용자 인증 객체
        lateinit var db: FirebaseFirestore   // firestore 데이터베이스 객체
        lateinit var lampDb: LampDb          // 가로등(공공데이터) SQLite 데이터베이스
    }

    override fun onCreate() {
        super.onCreate()
        // 카카오맵 SDK 초기화 (네이티브 앱 키는 res/values/keys.xml)
        KakaoMapSdk.init(this, getString(R.string.kakao_native_app_key))

        // FirebaseAuth 객체 생성
        auth = FirebaseAuth.getInstance()
        auth.useAppLanguage() // 앱의 언어환경정보에 기반하여 언어 설정

        // FirebaseFirestore 객체 생성
        db = FirebaseFirestore.getInstance()

        // 가로등 DB 객체 생성 (실제 DB 파일은 처음 조회할 때 만들어짐)
        lampDb = LampDb(this)
    }
}
