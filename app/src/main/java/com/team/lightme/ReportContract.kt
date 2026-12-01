package com.team.lightme

// 화면(액티비티)끼리 인텐트로 데이터를 주고받을 때 쓰는 키 모음
object ReportContract {
    const val EXTRA_LAT = "lat"
    const val EXTRA_LNG = "lng"
    const val EXTRA_CONTENT = "content"
    const val EXTRA_ADDRESS = "address"
    // true이면 위치 선택 화면에서 "다음"을 눌렀을 때 선택한 위치를 결과로 돌려주고 종료 (위치 변경용)
    const val EXTRA_RETURN_RESULT = "return_result"
}
