package com.team.lightme

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.gms.tasks.OnCompleteListener
import com.google.android.gms.tasks.Task
import com.google.firebase.auth.AuthResult
import com.team.lightme.MyApp.Companion.auth
import com.team.lightme.databinding.ActivityMainBinding

// 로그인 화면 (앱 시작 화면)
class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 이미 로그인되어 있으면(auth.currentUser가 null이 아니면) 바로 지도 화면으로 이동
        if (auth.currentUser != null) {
            showMapScreen()
            return
        }

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // 버튼 클릭 이벤트 처리기 등록 (SAM 기법 - 람다 함수)
        binding.buttonLogin.setOnClickListener { loginWithEmail() }
        binding.buttonSignUp.setOnClickListener {
            startActivity(Intent(this, SignUpActivity::class.java))
        }
    }

    // 이메일/비밀번호로 로그인 요청
    private fun loginWithEmail() {
        val email = binding.editTextEmail.text.toString().trim()
        val password = binding.editTextPassword.text.toString()

        // 입력한 내용의 유효성 검사
        if (email.isBlank()) {
            binding.editTextEmail.error = "이메일을 입력하세요."
            binding.editTextEmail.requestFocus()
            return
        }
        if (password.isBlank()) {
            binding.editTextPassword.error = "비밀번호를 입력하세요."
            binding.editTextPassword.requestFocus()
            return
        }

        // 로그인 처리 중에는 버튼을 눌러도 반응하지 않도록 비활성화
        setButtonsEnabled(false)

        // firebase에 로그인 요청
        val task: Task<AuthResult> = auth.signInWithEmailAndPassword(email, password)
        task.addOnCompleteListener(object : OnCompleteListener<AuthResult> {
            override fun onComplete(result: Task<AuthResult>) {
                setButtonsEnabled(true)
                if (!result.isSuccessful) {
                    Log.d("login", "로그인 실패: ${result.exception?.message}")
                    toast(getString(R.string.lm_login_fail))
                    return
                }
                showMapScreen()
            }
        })
    }

    // 지도 화면으로 이동하고 로그인 화면은 닫음 (뒤로가기로 로그인 화면에 돌아오지 않도록)
    private fun showMapScreen() {
        startActivity(Intent(this, MapActivity::class.java))
        finish()
    }

    // 버튼들의 활성화 / 비활성화 설정 : 매개변수가 true이면 활성화
    private fun setButtonsEnabled(enabled: Boolean) {
        binding.buttonLogin.isEnabled = enabled
        binding.buttonSignUp.isEnabled = enabled
    }

    // 토스트 띄워줌
    private fun toast(message: String) {
        Toast.makeText(baseContext, message, Toast.LENGTH_LONG).show()
    }
}
