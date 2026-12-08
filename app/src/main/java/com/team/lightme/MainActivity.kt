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

class MainActivity : AppCompatActivity() {
    private lateinit var binding: ActivityMainBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (auth.currentUser != null) {
            showMapScreen()
            return
        }

        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.buttonLogin.setOnClickListener { loginWithEmail() }
        binding.buttonSignUp.setOnClickListener {
            startActivity(Intent(this, SignUpActivity::class.java))
        }
    }

    private fun loginWithEmail() {
        val email = binding.editTextEmail.text.toString().trim()
        val password = binding.editTextPassword.text.toString()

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

        setButtonsEnabled(false)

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

    private fun showMapScreen() {
        startActivity(Intent(this, MapActivity::class.java))
        finish()
    }

    private fun setButtonsEnabled(enabled: Boolean) {
        binding.buttonLogin.isEnabled = enabled
        binding.buttonSignUp.isEnabled = enabled
    }

    private fun toast(message: String) {
        Toast.makeText(baseContext, message, Toast.LENGTH_LONG).show()
    }
}
