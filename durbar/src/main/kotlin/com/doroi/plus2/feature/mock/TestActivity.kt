package com.doroi.plus2.feature.mock

import android.app.AlertDialog
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.doroi.plus2.R
import java.util.Locale

class TestActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_SET_NUMBER = "setNumber"
        const val EXTRA_SUBJECT = "subject"

        private const val TAG_START = "test_start"
        private const val TAG_TEST = "test_questions"
        private const val TAG_RESULT = "test_result"
    }

    private val viewModel: TestViewModel by viewModels()

    private lateinit var tvTestTitle: TextView
    private lateinit var tvTimer: TextView
    private lateinit var timerPill: View
    private lateinit var progressLoad: ProgressBar

    private var subjectName = ""
    private var setNumber = 1

    private var leftDuringTest = false
    private var indexWhenLeft = -1
    private var quitDialog: AlertDialog? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )

        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_test)

        subjectName = intent.getStringExtra(EXTRA_SUBJECT).orEmpty()
        setNumber = intent.getIntExtra(EXTRA_SET_NUMBER, 1)

        if (subjectName.isBlank()) {
            finish()
            return
        }

        tvTestTitle = findViewById(R.id.tvTestTitle)
        tvTimer = findViewById(R.id.tvTimer)
        timerPill = findViewById(R.id.timerPill)
        progressLoad = findViewById(R.id.progressLoad)

        tvTestTitle.text = "$subjectName - Set $setNumber"

        findViewById<View>(R.id.btnTestBack).setOnClickListener { handleBack() }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                handleBack()
            }
        })

        if (!viewModel.started) {
            supportFragmentManager.findFragmentById(R.id.fragmentContainer)?.let {
                supportFragmentManager.beginTransaction().remove(it).commitNow()
            }
        }

        viewModel.failure.observe(this) { message ->
            if (message != null) {
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                finish()
            }
        }

        viewModel.secondsLeft.observe(this) { seconds -> showTimer(seconds) }
        viewModel.stage.observe(this) { stage -> render(stage) }

        viewModel.load(subjectName, setNumber)
    }

    override fun onStop() {
        super.onStop()
        quitDialog?.dismiss()
        quitDialog = null
        if (!isFinishing &&
            !isChangingConfigurations &&
            viewModel.stage.value == TestViewModel.Stage.TEST
        ) {
            leftDuringTest = true
            indexWhenLeft = viewModel.index
        }
    }

    override fun onStart() {
        super.onStart()
        if (leftDuringTest) {
            leftDuringTest = false
            if (viewModel.stage.value == TestViewModel.Stage.TEST) {
                skipCurrentQuestion()
            }
        }
    }

    private fun skipCurrentQuestion() {
        if (viewModel.index == indexWhenLeft) {
            viewModel.submit(-1)
        }
        indexWhenLeft = -1

        Toast.makeText(
            this,
            "You left the test. Question skipped.",
            Toast.LENGTH_SHORT
        ).show()

        if (viewModel.stage.value == TestViewModel.Stage.TEST) {
            supportFragmentManager.beginTransaction()
                .setReorderingAllowed(true)
                .replace(R.id.fragmentContainer, TestFragment(), TAG_TEST)
                .commitAllowingStateLoss()
        }
    }

    private fun showTimer(seconds: Int) {
        tvTimer.text = String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60)
        tvTimer.setTextColor(
            ContextCompat.getColor(
                this,
                if (seconds <= 10) R.color.brand_red else R.color.satin_blue
            )
        )
    }

    private fun render(stage: TestViewModel.Stage) {
        progressLoad.visibility =
            if (stage == TestViewModel.Stage.LOADING) View.VISIBLE else View.GONE
        timerPill.visibility =
            if (stage == TestViewModel.Stage.TEST) View.VISIBLE else View.GONE
        tvTestTitle.text =
            if (stage == TestViewModel.Stage.TEST) "Set $setNumber"
            else "$subjectName - Set $setNumber"

        val tag: String
        val fragment: Fragment
        when (stage) {
            TestViewModel.Stage.LOADING -> return
            TestViewModel.Stage.START -> {
                tag = TAG_START
                fragment = StartFragment()
            }
            TestViewModel.Stage.TEST -> {
                tag = TAG_TEST
                fragment = TestFragment()
            }
            TestViewModel.Stage.RESULT -> {
                tag = TAG_RESULT
                fragment = ResultFragment()
            }
        }

        val current = supportFragmentManager.findFragmentById(R.id.fragmentContainer)
        if (current != null && current.tag == tag) return

        supportFragmentManager.beginTransaction()
            .setReorderingAllowed(true)
            .replace(R.id.fragmentContainer, fragment, tag)
            .commit()
    }

    private fun handleBack() {
        if (viewModel.stage.value == TestViewModel.Stage.TEST) {
            Toast.makeText(
                this,
                "Back is disabled during the test",
                Toast.LENGTH_SHORT
            ).show()
        } else {
            finish()
        }
    }
}