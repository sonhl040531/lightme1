package com.team.lightme

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.provider.MediaStore
import android.util.Base64
import android.util.Log
import android.widget.Toast
import androidx.activity.result.ActivityResult
import androidx.activity.result.ActivityResultCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import com.team.lightme.MyApp.Companion.auth
import com.team.lightme.MyApp.Companion.db
import com.team.lightme.ReportContract.EXTRA_ADDRESS
import com.team.lightme.ReportContract.EXTRA_CONTENT
import com.team.lightme.ReportContract.EXTRA_LAT
import com.team.lightme.ReportContract.EXTRA_LNG
import com.team.lightme.ReportContract.EXTRA_RETURN_RESULT
import com.team.lightme.databinding.ActivityReportContentBinding
import java.io.ByteArrayOutputStream

// 제보 내용 입력 화면: 내용 + 사진(선택)을 입력하고 Firestore에 저장
class ReportContentActivity : AppCompatActivity() {

    private lateinit var binding: ActivityReportContentBinding
    private var lat = 0.0
    private var lng = 0.0
    private var address = "" // 위도·경도를 바꾼 주소 (못 찾으면 빈 문자열)
    private var photoBitmap: Bitmap? = null // 선택한 사진 (없으면 null)

    // 위치 변경: 위치 선택 화면에 갔다가 결과(좌표)를 돌려받음
    // StartActivityForResult : input은 Intent, output은 ActivityResult
    private val locationContract = ActivityResultContracts.StartActivityForResult()
    private val locationCallback = object : ActivityResultCallback<ActivityResult> {
        override fun onActivityResult(result: ActivityResult) {
            if (result.resultCode != RESULT_OK) {
                Toast.makeText(baseContext, "위치 변경 취소", Toast.LENGTH_SHORT).show()
                return
            }
            // 위치 선택 화면에서 보낸 좌표를 꺼냄
            val data = result.data ?: return
            lat = data.getDoubleExtra(EXTRA_LAT, lat)
            lng = data.getDoubleExtra(EXTRA_LNG, lng)
            showLocation()
        }
    }
    private val locationLauncher = registerForActivityResult(locationContract, locationCallback)

    // 카메라로 촬영 : TakePicturePreview - output은 촬영한 사진(Bitmap)
    private val takePictureLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicturePreview()
    ) { bitmap: Bitmap? ->
        if (bitmap == null) {
            Toast.makeText(baseContext, R.string.lm_photo_cancel, Toast.LENGTH_SHORT).show()
        } else {
            setPhoto(bitmap)
        }
    }

    // 갤러리에서 선택 : StartActivityForResult - 결과 인텐트의 data에 사진 주소(Uri)가 들어 있음
    private val galleryLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result: ActivityResult ->
        val uri = result.data?.data
        if (result.resultCode != RESULT_OK || uri == null) {
            Toast.makeText(baseContext, R.string.lm_photo_cancel, Toast.LENGTH_SHORT).show()
            return@registerForActivityResult
        }
        try {
            val option = BitmapFactory.Options()
            option.inSampleSize = 2 // 크기를 1/2로 줄여서 불러옴
            val input = contentResolver.openInputStream(uri)
            val bitmap = BitmapFactory.decodeStream(input, null, option)
            input?.close()
            if (bitmap == null) {
                Toast.makeText(baseContext, R.string.lm_photo_fail, Toast.LENGTH_LONG).show()
            } else {
                setPhoto(bitmap)
            }
        } catch (e: Exception) {
            Log.d("report", "사진 불러오기 실패: ${e.message}")
            Toast.makeText(baseContext, R.string.lm_photo_fail, Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityReportContentBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 위치 선택 화면에서 보내준 좌표 추출
        lat = intent.getDoubleExtra(EXTRA_LAT, 0.0)
        lng = intent.getDoubleExtra(EXTRA_LNG, 0.0)
        showLocation()

        binding.textBack.setOnClickListener { finish() }

        binding.buttonChangeLocation.setOnClickListener {
            val change = Intent(this, ReportLocationActivity::class.java)
            change.putExtra(EXTRA_RETURN_RESULT, true)
            change.putExtra(EXTRA_LAT, lat)
            change.putExtra(EXTRA_LNG, lng)
            locationLauncher.launch(change)
        }

        // 글자 수 표시 (최대 200자는 XML maxLength)
        binding.editTextContent.doAfterTextChanged { text ->
            binding.textCount.text = "${text?.length ?: 0}/200"
        }

        binding.buttonTakePhoto.setOnClickListener { takePictureLauncher.launch(null) }

        binding.buttonPickPhoto.setOnClickListener {
            // 암시적 인텐트 : 사진을 고를 수 있는 앱(갤러리)을 실행
            val pick = Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI)
            pick.type = "image/*"
            galleryLauncher.launch(pick)
        }

        binding.buttonSubmit.setOnClickListener {
            val content = binding.editTextContent.text.toString().trim()
            if (content.length < 5) {
                binding.editTextContent.error = "제보 내용을 5글자 이상 입력하세요."
                binding.editTextContent.requestFocus()
                return@setOnClickListener
            }
            saveReport(content)
        }
    }

    // Firestore DarkReports 컬렉션에 제보 저장 (DB 설계서의 필드 구성)
    private fun saveReport(content: String) {
        binding.buttonSubmit.isEnabled = false // 중복 등록 방지

        // 새 문서를 먼저 만들어서 문서 id를 얻고, 그 id를 제보 객체에도 넣어 둠
        val docRef = db.collection(Report.COLLECTION).document()
        val now = System.currentTimeMillis()
        val report = Report(
            id = docRef.id,
            userId = auth.currentUser?.uid ?: "",
            latitude = lat,
            longitude = lng,
            address = address,
            content = content,
            photoUrl = photoToString(),
            createdAt = now,
            updatedAt = now
        )

        docRef.set(report)
            .addOnSuccessListener {
                Log.d("report", "제보 등록 완료: ${report.id}")
                showDone(content)
            }
            .addOnFailureListener { error ->
                Log.d("report", "제보 등록 실패: ${error.message}")
                binding.buttonSubmit.isEnabled = true
                Toast.makeText(baseContext, "등록 실패: ${error.message}", Toast.LENGTH_LONG).show()
            }
    }

    // 완료 화면으로 이동 (명시적 인텐트에 데이터를 담아서 전달)
    private fun showDone(content: String) {
        val done = Intent(this, ReportDoneActivity::class.java)
        done.putExtra(EXTRA_LAT, lat)
        done.putExtra(EXTRA_LNG, lng)
        done.putExtra(EXTRA_CONTENT, content)
        done.putExtra(EXTRA_ADDRESS, address)
        startActivity(done)
        finish()
    }

    // 제보 위치를 주소로 표시 (못 찾으면 위도·경도)
    private fun showLocation() {
        address = ""
        binding.textLocation.setText(R.string.lm_address_loading)
        AddressHelper.find(this, lat, lng) { found: String? ->
            if (found == null) {
                binding.textLocation.text = getString(R.string.lm_coord_format, lat, lng)
            } else {
                address = found
                binding.textLocation.text = found
            }
        }
    }

    private fun setPhoto(bitmap: Bitmap) {
        photoBitmap = bitmap
        binding.ivPreview.setImageBitmap(bitmap)
    }

    // 사진을 작게 줄여(가로·세로 최대 640px) JPEG로 압축한 뒤 문자열(Base64)로 바꿈
    // → Firestore 문서 한 개의 크기 제한(1MB)을 넘지 않도록 함. 사진이 없으면 null
    private fun photoToString(): String? {
        val src = photoBitmap ?: return null
        val max = 640f
        var width = src.width.toFloat()
        var height = src.height.toFloat()
        if (width > max || height > max) {
            val scale = max / maxOf(width, height)
            width *= scale
            height *= scale
        }
        val bitmap = Bitmap.createScaledBitmap(src, width.toInt(), height.toInt(), true)
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 70, out)
        return "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
    }
}
