package com.doroi.plus2.data.model

data class MockQuestion(
    val questionId: String = "",
    val question: String = "",
    val options: List<String> = emptyList(),
    val answerIndex: Int = 0,
    val photos: List<String> = emptyList(),
    val subject: String = ""
) {
    companion object {
        const val OPTION_COUNT = 4
        const val MAX_PHOTOS = 4
    }

    fun validate(): Boolean {
        return question.isNotBlank() &&
            options.size == OPTION_COUNT &&
            options.all { it.isNotBlank() } &&
            answerIndex in 0 until OPTION_COUNT &&
            photos.size <= MAX_PHOTOS
    }
}

data class Mock(
    val subject: String = "",
    val questions: Map<String, MockQuestion> = emptyMap()
)