package com.doroi.plus2.feature.mock

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.CountDownTimer
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.data.model.MockQuestion
import com.doroi.plus2.data.model.MockSetConfig
import kotlin.math.ceil

class TestFragment : Fragment(R.layout.fragment_test) {

    private val viewModel: TestViewModel by activityViewModels()

    private lateinit var tvProgress: TextView
    private lateinit var progressTimer: ProgressBar
    private lateinit var tvQuestion: TextView
    private lateinit var llPhotos: LinearLayout
    private lateinit var llOptions: LinearLayout
    private lateinit var btnNext: TextView

    private val optionRows = mutableListOf<View>()
    private var selected = -1
    private var timer: CountDownTimer? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        tvProgress = view.findViewById(R.id.tvProgress)
        progressTimer = view.findViewById(R.id.progressTimer)
        tvQuestion = view.findViewById(R.id.tvTestQuestion)
        llPhotos = view.findViewById(R.id.llTestPhotos)
        llOptions = view.findViewById(R.id.llOptions)
        btnNext = view.findViewById(R.id.btnNext)

        progressTimer.max = MockSetConfig.SECONDS_PER_QUESTION * 1000

        btnNext.setOnClickListener { submit(selected) }

        if (viewModel.questions.isEmpty()) return
        showQuestion()
    }

    private fun submit(choice: Int) {
        timer?.cancel()
        viewModel.submit(choice)
        if (viewModel.stage.value == TestViewModel.Stage.TEST && isAdded) {
            showQuestion()
        }
    }

    private fun showQuestion() {
        selected = -1
        val index = viewModel.index
        val question = viewModel.questions[index]

        tvProgress.text = "Question ${index + 1} of ${viewModel.questions.size}"
        tvQuestion.text = question.question

        llPhotos.removeAllViews()
        if (question.photos.isEmpty()) {
            llPhotos.visibility = View.GONE
        } else {
            llPhotos.visibility = View.VISIBLE
            question.photos.take(MockQuestion.MAX_PHOTOS).forEachIndexed { i, url ->
                val image = ImageView(requireContext())
                val params = LinearLayout.LayoutParams(0, dp(110), 1f)
                if (i > 0) params.marginStart = dp(8)
                image.layoutParams = params
                image.scaleType = ImageView.ScaleType.CENTER_CROP
                Glide.with(this).load(url).centerCrop().into(image)
                llPhotos.addView(image)
            }
        }

        val labels = listOf("A", "B", "C", "D")
        llOptions.removeAllViews()
        optionRows.clear()
        question.options.forEachIndexed { i, option ->
            val row = layoutInflater.inflate(R.layout.item_test_option, llOptions, false)
            row.findViewById<TextView>(R.id.tvOptionLetter).text = labels.getOrElse(i) { "" }
            row.findViewById<TextView>(R.id.tvOptionText).text = option
            row.setOnClickListener { selectOption(i) }
            applyOptionStyle(row, false)
            llOptions.addView(row)
            optionRows.add(row)
        }

        btnNext.text = if (index == viewModel.questions.size - 1) "Finish" else "Next"
        startTimer()
    }

    private fun selectOption(position: Int) {
        selected = position
        optionRows.forEachIndexed { i, row -> applyOptionStyle(row, i == position) }
    }

    private fun applyOptionStyle(row: View, isSelected: Boolean) {
        val context = requireContext()

        val card = GradientDrawable()
        card.cornerRadius = dp(18).toFloat()
        if (isSelected) {
            card.setColor(ContextCompat.getColor(context, R.color.icon_bg_light))
            card.setStroke(dp(2), ContextCompat.getColor(context, R.color.colorPrimary))
        } else {
            card.setColor(Color.parseColor("#F5F8FE"))
        }
        row.background = card

        val letter = row.findViewById<TextView>(R.id.tvOptionLetter)
        val tile = GradientDrawable()
        tile.cornerRadius = dp(12).toFloat()
        if (isSelected) {
            tile.setColor(ContextCompat.getColor(context, R.color.colorPrimary))
            letter.setTextColor(Color.WHITE)
        } else {
            tile.setColor(Color.parseColor("#E3EDFD"))
            letter.setTextColor(ContextCompat.getColor(context, R.color.satin_blue))
        }
        letter.background = tile
    }

    private fun startTimer() {
        timer?.cancel()
        val total = MockSetConfig.SECONDS_PER_QUESTION * 1000L
        updateTimerUi(total)
        timer = object : CountDownTimer(total, 100L) {
            override fun onTick(millisUntilFinished: Long) {
                if (!isAdded) return
                updateTimerUi(millisUntilFinished)
            }

            override fun onFinish() {
                if (!isAdded) return
                updateTimerUi(0L)
                submit(-1)
            }
        }.start()
    }

    private fun updateTimerUi(millisLeft: Long) {
        val seconds = ceil(millisLeft / 1000.0).toInt()
        viewModel.updateSecondsLeft(seconds)
        progressTimer.progress = millisLeft.toInt()
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    override fun onDestroyView() {
        super.onDestroyView()
        timer?.cancel()
        timer = null
    }
}