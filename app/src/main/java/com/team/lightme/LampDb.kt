package com.team.lightme

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log

// 공공데이터 보안등(서울 강동구·동대문구) CSV를 SQLite에 넣어두고, 지도 주변 가로등만 꺼내 쓰는 DB
// - 앱을 처음 실행할 때 assets/lamps.csv를 읽어 한 번만 저장 (onCreate)
// - 이후에는 지도 중심 주변의 가로등만 조회
// - 객체는 MyApp에서 하나만 만들어 MyApp.lampDb 로 사용
class LampDb(private val context: Context) : SQLiteOpenHelper(context, "lamps.db", null, 1) {

    companion object {
        const val TABLE = "Streetlights"
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE $TABLE (" +
                    "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                    "name TEXT, lat REAL, lng REAL, address TEXT, info TEXT, " +
                    "broken INTEGER DEFAULT 0)"
        )
        importCsv(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS $TABLE")
        onCreate(db)
    }

    // assets/lamps.csv → DB
    // 1만 줄을 한 줄씩 따로 저장하면 느리므로 트랜잭션 하나로 묶어서 한 번에 저장
    private fun importCsv(db: SQLiteDatabase) {
        var count = 0
        db.beginTransaction()
        try {
            val lines = context.assets.open("lamps.csv").bufferedReader().readLines()
            for (i in 1 until lines.size) { // 0번 줄은 제목 줄이라 건너뜀
                val col = lines[i].split(",")
                if (col.size < 5) continue

                val values = ContentValues()
                values.put("name", col[0])
                values.put("lat", col[1].toDouble())
                values.put("lng", col[2].toDouble())
                values.put("address", col[3])
                values.put("info", col[4])
                db.insert(TABLE, null, values)
                count++
            }
            db.setTransactionSuccessful()
        } catch (e: Exception) {
            Log.d("lampdb", "CSV 불러오기 실패: ${e.message}")
        } finally {
            db.endTransaction()
        }
        Log.d("lampdb", "가로등 $count 개 저장")
    }

    // 지도 중심(lat, lng) 주변 사각형 범위(위아래 dLat, 좌우 dLng)의 가로등 조회 (최대 limit 개)
    fun findAround(lat: Double, lng: Double, dLat: Double, dLng: Double, limit: Int): List<Lamp> {
        val result = mutableListOf<Lamp>()
        val sql = "SELECT id, name, lat, lng, address, info, broken FROM $TABLE " +
                "WHERE lat BETWEEN ? AND ? AND lng BETWEEN ? AND ? LIMIT $limit"
        val args = arrayOf(
            (lat - dLat).toString(), (lat + dLat).toString(),
            (lng - dLng).toString(), (lng + dLng).toString()
        )
        val cursor = readableDatabase.rawQuery(sql, args)
        while (cursor.moveToNext()) {
            val lamp = Lamp(
                id = "L" + cursor.getLong(0),
                name = cursor.getString(1),
                lat = cursor.getDouble(2),
                lng = cursor.getDouble(3),
                address = cursor.getString(4),
                info = cursor.getString(5),
                broken = cursor.getInt(6) == 1
            )
            result.add(lamp)
        }
        cursor.close()
        return result
    }
}
