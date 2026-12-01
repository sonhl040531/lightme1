package com.team.lightme

import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.auth.UserProfileChangeRequest
import com.team.lightme.MyApp.Companion.auth
import com.team.lightme.MyApp.Companion.db
import com.team.lightme.databinding.ActivitySignupBinding

// 회원가입 화면
class SignUpActivity : AppCompatActivity() {
    private lateinit var binding: ActivitySignupBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySignupBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.textBack.setOnClickListener { finish() }
        binding.buttonSignUpSubmit.setOnClickListener { createEmailAccount() }
    }

    // 회원가입 : 계정을 만드는 요청 처리
    private fun createEmailAccount() {
        val nickname = binding.editTextNickname.text.toString().trim()
        val email = binding.editTextEmail.text.toString().trim()
        val password = binding.editTextPassword.text.toString()
        val confirm = binding.editTextPasswordConfirm.text.toString()

        // 입력한 내용의 유효성 검사 (실패하면 안내 후 현재 화면 유지)
        if (!validateSignup(nickname, email, password, confirm)) return

        // 계정을 만드는 동안 버튼을 비활성화 (중복 가입 방지)
        binding.buttonSignUpSubmit.isEnabled = false

        // firebase에 계정 생성을 요청
        auth.createUserWithEmailAndPassword(email, password).addOnCompleteListener { task ->
            if (!task.isSuccessful) {
                Log.d("signup", "회원가입 실패: ${task.exception?.message}")
                toast("${getString(R.string.lm_signup_fail)}\n${task.exception?.message}")
                binding.buttonSignUpSubmit.isEnabled = true
                return@addOnCompleteListener
            }

            val user = auth.currentUser
            if (user == null) {
                toast(getString(R.string.lm_signup_fail))
                binding.buttonSignUpSubmit.isEnabled = true
                return@addOnCompleteListener
            }

            // 닉네임을 사용자 프로필에 저장
            val profile = UserProfileChangeRequest.Builder()
                .setDisplayName(nickname)
                .build()
            user.updateProfile(profile)

            // Firestore Users 컬렉션에 회원 정보 저장 (DB 설계서: userId, email, nickname, createdAt)
            val userInfo = hashMapOf(
                "userId" to user.uid,
                "email" to email,
                "nickname" to nickname,
                "createdAt" to System.currentTimeMillis()
            )
            db.collection("Users").document(user.uid).set(userInfo)

            toast(getString(R.string.lm_signup_success))
            // 가입하면 자동으로 로그인 상태가 되므로 로그아웃 후 로그인 화면으로 돌아감
            auth.signOut()
            finish()
        }
    }

    // 회원가입시 입력한 값들의 유효성 검사
    // 잘못된 칸에는 error 표시를 하고 그 칸으로 커서를 옮김
    private fun validateSignup(nickname: String, email: String, password: String, confirm: String): Boolean {
        if (nickname.isBlank()) {
            binding.editTextNickname.error = "닉네임을 입력하세요."
            binding.editTextNickname.requestFocus()
            return false
        }
        if (email.isBlank()) {
            binding.editTextEmail.error = "이메일을 입력하세요."
            binding.editTextEmail.requestFocus()
            return false
        }
        if (password.length < 6) {
            binding.editTextPassword.error = getString(R.string.lm_password_short)
            binding.editTextPassword.requestFocus()
            return false
        }
        if (password != confirm) {
            binding.editTextPasswordConfirm.error = getString(R.string.lm_password_mismatch)
            binding.editTextPasswordConfirm.requestFocus()
            return false
        }
        return true
    }

    // 토스트 띄워줌
    private fun toast(message: String) {
        Toast.makeText(baseContext, message, Toast.LENGTH_LONG).show()
    }
}
