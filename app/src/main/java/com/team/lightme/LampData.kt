package com.team.lightme

// 가로등(보안등) 한 개의 정보. 공공데이터 CSV → SQLite(LampDb)에서 조회
data class Lamp(
    val id: String,      // 지도 마커 id ("L" + DB 번호)
    val name: String,    // 공공데이터의 등번호/위치명
    val lat: Double,
    val lng: Double,
    val address: String,
    val info: String,    // 종류·램프·설치형태
    val broken: Boolean
)

// 제보 한 건 (Firestore DarkReports 컬렉션의 문서 하나)
// 필드 이름을 Firestore 문서의 필드 이름과 똑같이 맞춰서 toObject()로 바로 바꿀 수 있게 함
// toObject()를 쓰려면 모든 필드에 기본값이 있어야 하고, 값을 넣을 수 있게 var로 선언해야 함
data class Report(
    var id: String = "",          // 문서 id
    var userId: String = "",      // 작성자 uid
    var latitude: Double = 0.0,
    var longitude: Double = 0.0,
    var address: String = "",
    var content: String = "",
    var photoUrl: String? = null, // 사진 (없으면 null)
    var reportType: String = TYPE_DARK,
    var status: String = STATUS_RECEIVED,
    var createdAt: Long = 0,
    var updatedAt: Long = 0
) {
    companion object {
        const val COLLECTION = "DarkReports"
        const val TYPE_DARK = "어두운 길"
        const val STATUS_RECEIVED = "접수"
        const val STATUS_RESOLVED = "해결"
    }
}
