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

class ReportContentActivity : AppCompatActivity() {

    private lateinit var binding: ActivityReportContentBinding
    private var lat = 0.0
    private var lng = 0.0
    private var address = ""
    private var photoBitmap: Bitmap? = null

    private val locationContract = ActivityResultContracts.StartActivityForResult()
    private val locationCallback = object : ActivityResultCallback<ActivityResult> {
        override fun onActivityResult(result: ActivityResult) {
            if (result.resultCode != RESULT_OK) {
                Toast.makeText(baseContext, "위치 변경 취소", Toast.LENGTH_SHORT).show()
                return
            }
            val data = result.data ?: return
            lat = data.getDoubleExtra(EXTRA_LAT, lat)
            lng = data.getDoubleExtra(EXTRA_LNG, lng)
            showLocation()
        }
    }
    private val locationLauncher = registerForActivityResult(locationContract, locationCallback)

    private val takePictureLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicturePreview()
    ) { bitmap: Bitmap? ->
        if (bitmap == null) {
            Toast.makeText(baseContext, R.string.lm_photo_cancel, Toast.LENGTH_SHORT).show()
        } else {
            setPhoto(bitmap)
        }
    }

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
            option.inSampleSize = 2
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

        binding.editTextContent.doAfterTextChanged { text ->
            binding.textCount.text = "${text?.length ?: 0}/200"
        }

        binding.buttonTakePhoto.setOnClickListener { takePictureLauncher.launch(null) }

        binding.buttonPickPhoto.setOnClickListener {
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

    private fun saveReport(content: String) {
        binding.buttonSubmit.isEnabled = false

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

    private fun showDone(content: String) {
        val done = Intent(this, ReportDoneActivity::class.java)
        done.putExtra(EXTRA_LAT, lat)
        done.putExtra(EXTRA_LNG, lng)
        done.putExtra(EXTRA_CONTENT, content)
        done.putExtra(EXTRA_ADDRESS, address)
        startActivity(done)
        finish()
    }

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
