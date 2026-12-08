package com.team.lightme

import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.firebase.auth.UserProfileChangeRequest
import com.team.lightme.MyApp.Companion.auth
import com.team.lightme.MyApp.Companion.db
import com.team.lightme.databinding.ActivitySignupBinding

class SignUpActivity : AppCompatActivity() {
    private lateinit var binding: ActivitySignupBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySignupBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.textBack.setOnClickListener { finish() }
        binding.buttonSignUpSubmit.setOnClickListener { createEmailAccount() }
    }

    private fun createEmailAccount() {
        val nickname = binding.editTextNickname.text.toString().trim()
        val email = binding.editTextEmail.text.toString().trim()
        val password = binding.editTextPassword.text.toString()
        val confirm = binding.editTextPasswordConfirm.text.toString()

        if (!validateSignup(nickname, email, password, confirm)) return

        binding.buttonSignUpSubmit.isEnabled = false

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

            val profile = UserProfileChangeRequest.Builder()
                .setDisplayName(nickname)
                .build()
            user.updateProfile(profile)

            val userInfo = hashMapOf(
                "userId" to user.uid,
                "email" to email,
                "nickname" to nickname,
                "createdAt" to System.currentTimeMillis()
            )
            db.collection("Users").document(user.uid).set(userInfo)

            toast(getString(R.string.lm_signup_success))
            auth.signOut()
            finish()
        }
    }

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

    private fun toast(message: String) {
        Toast.makeText(baseContext, message, Toast.LENGTH_LONG).show()
    }
}
