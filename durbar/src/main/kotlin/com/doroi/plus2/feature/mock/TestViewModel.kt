package com.doroi.plus2.feature.mock

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.data.model.MockQuestion
import com.doroi.plus2.data.model.MockSetConfig
import com.doroi.plus2.data.repository.MockLocalStore

class TestViewModel(application: Application) : AndroidViewModel(application) {

    enum class Stage { LOADING, START, TEST, RESULT }

    private val _stage = MutableLiveData(Stage.LOADING)
    val stage: LiveData<Stage> = _stage

    private val _failure = MutableLiveData<String?>(null)
    val failure: LiveData<String?> = _failure

    private val _secondsLeft = MutableLiveData(MockSetConfig.SECONDS_PER_QUESTION)
    val secondsLeft: LiveData<Int> = _secondsLeft

    val questions = mutableListOf<MockQuestion>()

    private var base: List<MockQuestion> = emptyList()

    var answers = IntArray(0)
        private set

    var index = 0
        private set

    var started = false
        private set

    var subject = ""
        private set

    var setNumber = 1
        private set

    fun load(subject: String, setNumber: Int) {
        if (started) return
        started = true
        this.subject = subject
        this.setNumber = setNumber

        FirebaseUtils.mocksCol().get()
            .addOnSuccessListener { snapshot ->
                val byId = LinkedHashMap<String, MockQuestion>()
                for (doc in snapshot.documents) {
                    val name = doc.getString("subject") ?: doc.id
                    if (name != subject) continue
                    val raw = doc.get("questions") as? Map<*, *> ?: continue
                    for ((key, value) in raw) {
                        val item = FirebaseUtils.parseMockQuestion(key.toString(), value) ?: continue
                        val id = item.questionId.ifBlank { key.toString() }
                        if (id.isBlank()) continue
                        byId[id] = item.copy(
                            subject = item.subject.ifBlank { name },
                            questionId = id
                        )
                    }
                }

                val orderedIds = MockLocalStore.orderedIds(
                    getApplication<Application>(),
                    subject,
                    byId.keys.toList()
                )
                val arranged = orderedIds.mapNotNull { byId[it] }

                val perSet = MockSetConfig.QUESTIONS_PER_SET
                val from = (setNumber - 1) * perSet
                val to = from + perSet
                if (setNumber < 1 || arranged.size < to) {
                    _failure.value = "This set isn't available yet"
                    return@addOnSuccessListener
                }

                base = arranged.subList(from, to).toList()
                questions.clear()
                questions.addAll(base)
                answers = IntArray(questions.size) { -1 }
                index = 0
                _stage.value = Stage.START
            }
            .addOnFailureListener { error ->
                _failure.value = "Couldn't load questions: ${error.message}"
            }
    }

    fun start() {
        val presented = base.shuffled().map { question ->
            val order = question.options.indices.shuffled()
            question.copy(
                options = order.map { question.options[it] },
                answerIndex = order.indexOf(question.answerIndex)
            )
        }
        questions.clear()
        questions.addAll(presented)
        answers = IntArray(questions.size) { -1 }
        index = 0
        _secondsLeft.value = MockSetConfig.SECONDS_PER_QUESTION
        _stage.value = Stage.TEST
    }

    fun updateSecondsLeft(value: Int) {
        _secondsLeft.value = value
    }

    fun submit(choice: Int) {
        if (_stage.value != Stage.TEST || questions.isEmpty()) return
        answers[index] = choice
        if (index == questions.size - 1) {
            _stage.value = Stage.RESULT
        } else {
            index++
        }
    }

    fun score(): Int {
        var score = 0
        questions.forEachIndexed { i, question ->
            if (answers[i] == question.answerIndex) score++
        }
        return score
    }

    fun skippedCount(): Int = answers.count { it == -1 }

    fun passed(): Boolean = score() >= MockSetConfig.PASS_MARK
}