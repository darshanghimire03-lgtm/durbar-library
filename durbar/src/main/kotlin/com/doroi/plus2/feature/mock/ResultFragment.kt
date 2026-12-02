package com.doroi.plus2.feature.mock

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import com.doroi.plus2.R
import com.doroi.plus2.data.model.MockSetConfig

class ResultFragment : Fragment(R.layout.fragment_test_result) {

    private val viewModel: TestViewModel by activityViewModels()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val ivResultIcon = view.findViewById<ImageView>(R.id.ivResultIcon)
        val tvResultTitle = view.findViewById<TextView>(R.id.tvResultTitle)
        val tvResultScore = view.findViewById<TextView>(R.id.tvResultScore)
        val tvResultStats = view.findViewById<TextView>(R.id.tvResultStats)
        val llSuggestions = view.findViewById<LinearLayout>(R.id.llSuggestions)
        val btnFinish = view.findViewById<View>(R.id.btnFinish)

        btnFinish.setOnClickListener { requireActivity().finish() }

        val total = viewModel.questions.size
        if (total == 0) {
            requireActivity().finish()
            return
        }

        val score = viewModel.score()
        val skipped = viewModel.skippedCount()
        val wrong = total - score - skipped
        val passed = viewModel.passed()

        if (passed) {
            ivResultIcon.setImageResource(R.drawable.ic_result_passed)
            tvResultTitle.text = "Passed"
            tvResultTitle.setTextColor(Color.parseColor("#2E7D32"))
        } else {
            ivResultIcon.setImageResource(R.drawable.ic_result_failed)
            tvResultTitle.text = "Failed"
            tvResultTitle.setTextColor(ContextCompat.getColor(requireContext(), R.color.brand_red))
        }

        tvResultScore.text = "$score / $total"
        tvResultStats.text = "$score correct  ·  $wrong wrong  ·  $skipped skipped"

        llSuggestions.removeAllViews()
        buildSuggestions(score, total, wrong, skipped, passed).forEachIndexed { i, tip ->
            if (i > 0) llSuggestions.addView(buildDivider())
            val row = layoutInflater.inflate(R.layout.item_suggestion, llSuggestions, false)
            row.findViewById<TextView>(R.id.tvSuggestionNumber).text = (i + 1).toString()
            row.findViewById<TextView>(R.id.tvSuggestionText).text = tip
            llSuggestions.addView(row)
        }
    }

    private fun buildDivider(): View {
        val density = resources.displayMetrics.density
        val divider = View(requireContext())
        val params = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            (1 * density).toInt().coerceAtLeast(1)
        )
        params.marginStart = (18 * density).toInt()
        params.marginEnd = (18 * density).toInt()
        divider.layoutParams = params
        divider.setBackgroundColor(Color.parseColor("#E1EAF8"))
        return divider
    }

    private fun buildSuggestions(
        score: Int,
        total: Int,
        wrong: Int,
        skipped: Int,
        passed: Boolean
    ): List<String> {
        val percent = score * 100 / total
        val tips = mutableListOf<String>()

        if (score == total) {
            tips.add("Perfect score. Move on to the next set to keep challenging yourself.")
        } else if (percent >= 80) {
            tips.add("Great result. A little more practice and you will be close to a perfect score.")
        } else if (passed) {
            tips.add("You passed, but there is room to improve. Revise the weaker topics and try again.")
        } else {
            val shortBy = MockSetConfig.PASS_MARK - score
            tips.add("You needed ${MockSetConfig.PASS_MARK} correct answers and were $shortBy short.")
            tips.add("Revise your ${viewModel.subject} notes and units before trying this set again.")
        }

        if (skipped > 0) {
            tips.add("$skipped question(s) ran out of time. Practise answering faster, you get ${MockSetConfig.SECONDS_PER_QUESTION} seconds each.")
        }

        if (wrong > 0 && !passed) {
            tips.add("Retake this set after revising to see your progress. The questions and options will be in a new order.")
        }

        return tips
    }
}