package com.doroi.plus2.feature.mock

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import com.doroi.plus2.R
import com.doroi.plus2.data.model.MockSetConfig

class StartFragment : Fragment(R.layout.fragment_test_start) {

    private val viewModel: TestViewModel by activityViewModels()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val tvStartSubject = view.findViewById<TextView>(R.id.tvStartSubject)
        val llRules = view.findViewById<LinearLayout>(R.id.llRules)
        val btnStartTest = view.findViewById<View>(R.id.btnStartTest)

        tvStartSubject.text =
            "${viewModel.subject} - Set ${viewModel.setNumber} · ${viewModel.questions.size} questions"

        val rules = listOf(
            "This set has ${viewModel.questions.size} questions, all from ${viewModel.subject}.",
            "Questions and their options appear in a random order every time.",
            "You get ${MockSetConfig.SECONDS_PER_QUESTION} seconds for each question.",
            "When the time ends, the question is skipped and the next one opens.",
            "Choose an option and tap Next. You can't go back to a previous question.",
            "Every correct answer gives 1 point. Wrong answers don't lose points.",
            "You need at least ${MockSetConfig.PASS_MARK} correct answers to pass.",
            "Leaving the test in the middle will lose your progress."
        )

        llRules.removeAllViews()
        rules.forEachIndexed { i, text ->
            val row = layoutInflater.inflate(R.layout.item_rule, llRules, false)
            row.findViewById<TextView>(R.id.tvRuleNumber).text = (i + 1).toString()
            row.findViewById<TextView>(R.id.tvRuleText).text = text
            llRules.addView(row)
        }

        btnStartTest.setOnClickListener { viewModel.start() }
    }
}