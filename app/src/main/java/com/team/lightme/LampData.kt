package com.team.lightme

data class Lamp(
    val id: String,
    val name: String,
    val lat: Double,
    val lng: Double,
    val address: String,
    val info: String,
    val broken: Boolean
)

data class Report(
    var id: String = "",
    var userId: String = "",
    var latitude: Double = 0.0,
    var longitude: Double = 0.0,
    var address: String = "",
    var content: String = "",
    var photoUrl: String? = null,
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
