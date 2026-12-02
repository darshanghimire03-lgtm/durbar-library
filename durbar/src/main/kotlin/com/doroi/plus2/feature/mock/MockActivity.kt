package com.doroi.plus2.feature.mock

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.util.AttributeSet
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.AppCompatImageView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.core.upload.UploadHelper
import com.doroi.plus2.data.model.MockQuestion
import com.doroi.plus2.data.model.Subjects
import com.doroi.plus2.data.model.User
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldPath
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.SetOptions

class SquareImageView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : AppCompatImageView(context, attrs) {
    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val size = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(size, size)
    }
}

private fun dp(context: Context, value: Int): Int =
    (value * context.resources.displayMetrics.density).toInt()

private fun buildPhotoRow(container: LinearLayout, items: List<Any>, onRemove: ((Int) -> Unit)?) {
    container.removeAllViews()
    val ctx = container.context
    for (i in 0 until MockQuestion.MAX_PHOTOS) {
        val slot = FrameLayout(ctx)
        val slotParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        slotParams.marginEnd = if (i < MockQuestion.MAX_PHOTOS - 1) dp(ctx, 8) else 0
        slot.layoutParams = slotParams

        if (i < items.size) {
            val image = SquareImageView(ctx)
            image.scaleType = ImageView.ScaleType.CENTER_CROP
            image.setBackgroundResource(R.drawable.edittext_bg)
            image.layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            Glide.with(ctx).asDrawable().load(items[i]).centerCrop().into(image)
            slot.addView(image)

            if (onRemove != null) {
                val close = ImageView(ctx)
                val closeParams = FrameLayout.LayoutParams(dp(ctx, 22), dp(ctx, 22))
                closeParams.gravity = Gravity.TOP or Gravity.END
                closeParams.setMargins(dp(ctx, 4), dp(ctx, 4), dp(ctx, 4), dp(ctx, 4))
                close.layoutParams = closeParams
                close.setImageResource(R.drawable.ic_close)
                close.setBackgroundResource(R.drawable.circle_button_bg)
                close.backgroundTintList =
                    ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.brand_red))
                close.setColorFilter(Color.WHITE)
                close.setPadding(dp(ctx, 4), dp(ctx, 4), dp(ctx, 4), dp(ctx, 4))
                close.setOnClickListener { onRemove(i) }
                slot.addView(close)
            }
        }
        container.addView(slot)
    }
}

class MockQuestionAdapter(
    private val items: List<MockQuestion>,
    private val onLongPress: ((MockQuestion) -> Unit)? = null
) : RecyclerView.Adapter<MockQuestionAdapter.QuestionViewHolder>() {

    private val expandedKeys = mutableSetOf<String>()

    var canExpand: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (!value) expandedKeys.clear()
            notifyDataSetChanged()
        }

    class QuestionViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvSubject: TextView = view.findViewById(R.id.tvMockSubject)
        val tvQuestion: TextView = view.findViewById(R.id.tvMockQuestion)
        val llPhotos: LinearLayout = view.findViewById(R.id.llMockPhotos)
        val ivExpand: ImageView = view.findViewById(R.id.ivMockExpand)
        val tvHint: TextView = view.findViewById(R.id.tvMockHint)
        val llDetails: LinearLayout = view.findViewById(R.id.llMockDetails)
        val options: List<TextView> = listOf(
            view.findViewById(R.id.tvMockOption1),
            view.findViewById(R.id.tvMockOption2),
            view.findViewById(R.id.tvMockOption3),
            view.findViewById(R.id.tvMockOption4)
        )
    }

    private fun keyFor(item: MockQuestion, position: Int): String =
        item.questionId.ifBlank { "${item.subject}#$position" }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): QuestionViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_mock_question, parent, false)
        return QuestionViewHolder(view)
    }

    override fun onBindViewHolder(holder: QuestionViewHolder, position: Int) {
        val item = items[position]
        val ctx = holder.itemView.context
        val key = keyFor(item, position)
        val expanded = canExpand && expandedKeys.contains(key)

        holder.tvSubject.text = "${item.subject}  •  Q${position + 1}"
        holder.tvQuestion.text = item.question

        if (item.photos.isEmpty()) {
            holder.llPhotos.visibility = View.GONE
        } else {
            holder.llPhotos.visibility = View.VISIBLE
            buildPhotoRow(holder.llPhotos, item.photos.take(MockQuestion.MAX_PHOTOS), null)
        }

        val labels = listOf("A", "B", "C", "D")
        holder.options.forEachIndexed { index, textView ->
            val option = item.options.getOrNull(index)
            if (option == null) {
                textView.visibility = View.GONE
                return@forEachIndexed
            }
            textView.visibility = View.VISIBLE
            val isCorrect = index == item.answerIndex
            if (isCorrect) {
                textView.text = "${labels[index]}. $option  ✓"
                textView.setTextColor(Color.parseColor("#2E7D32"))
                textView.setTypeface(null, Typeface.BOLD)
            } else {
                textView.text = "${labels[index]}. $option"
                textView.setTextColor(ContextCompat.getColor(ctx, R.color.navy_blue))
                textView.setTypeface(null, Typeface.NORMAL)
            }
        }

        if (canExpand) {
            holder.ivExpand.visibility = View.VISIBLE
            holder.ivExpand.rotation = if (expanded) 180f else 0f
            holder.llDetails.visibility = if (expanded) View.VISIBLE else View.GONE
            holder.tvHint.visibility = if (expanded) View.GONE else View.VISIBLE

            holder.itemView.isClickable = true
            holder.itemView.setOnClickListener {
                val adapterPosition = holder.bindingAdapterPosition
                if (adapterPosition == RecyclerView.NO_POSITION) return@setOnClickListener
                val clickedKey = keyFor(items[adapterPosition], adapterPosition)
                if (!expandedKeys.add(clickedKey)) {
                    expandedKeys.remove(clickedKey)
                }
                notifyItemChanged(adapterPosition)
            }

            if (onLongPress != null) {
                holder.itemView.setOnLongClickListener {
                    val adapterPosition = holder.bindingAdapterPosition
                    if (adapterPosition == RecyclerView.NO_POSITION) return@setOnLongClickListener false
                    onLongPress.invoke(items[adapterPosition])
                    true
                }
            } else {
                holder.itemView.setOnLongClickListener(null)
                holder.itemView.isLongClickable = false
            }
        } else {
            holder.ivExpand.visibility = View.GONE
            holder.llDetails.visibility = View.GONE
            holder.tvHint.visibility = View.GONE
            holder.itemView.setOnClickListener(null)
            holder.itemView.isClickable = false
            holder.itemView.setOnLongClickListener(null)
            holder.itemView.isLongClickable = false
        }
    }

    override fun getItemCount(): Int = items.size
}

class MockActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_SUBJECT = "subject"

        fun open(context: Context, subject: String) {
            val intent = Intent(context, MockActivity::class.java)
            intent.putExtra(EXTRA_SUBJECT, subject)
            context.startActivity(intent)
        }
    }

    private data class QuestionEntry(
        val nodeSubject: String,
        val question: MockQuestion
    )

    private lateinit var recyclerView: RecyclerView
    private lateinit var tvEmpty: TextView
    private lateinit var btnAddQuestion: View
    private lateinit var adapter: MockQuestionAdapter

    private val questions = mutableListOf<MockQuestion>()
    private var allEntries: List<QuestionEntry> = emptyList()
    private var currentUser: User? = null
    private var userLoaded = false
    private var defaultEmptyText = ""
    private var requestedSubject = ""

    private var userRegistration: ListenerRegistration? = null
    private var mocksRegistration: ListenerRegistration? = null

    private val pickedUris = mutableListOf<Uri>()
    private val existingPhotos = mutableListOf<String>()
    private var onPhotosChanged: (() -> Unit)? = null

    private val pickPhotosLauncher = registerForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isEmpty()) return@registerForActivityResult
        val remaining = MockQuestion.MAX_PHOTOS - (existingPhotos.size + pickedUris.size)
        if (remaining <= 0) {
            Toast.makeText(this, "Maximum ${MockQuestion.MAX_PHOTOS} photos allowed", Toast.LENGTH_SHORT).show()
            return@registerForActivityResult
        }
        if (uris.size > remaining) {
            Toast.makeText(this, "Only $remaining more photo(s) allowed", Toast.LENGTH_SHORT).show()
        }
        pickedUris.addAll(uris.take(remaining))
        onPhotosChanged?.invoke()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_mock)

        val extraSubject = intent.getStringExtra(EXTRA_SUBJECT).orEmpty().trim()
        requestedSubject = Subjects.ALL.firstOrNull { it.equals(extraSubject, ignoreCase = true) }
            ?: extraSubject

        recyclerView = findViewById(R.id.rvMockQuestions)
        tvEmpty = findViewById(R.id.tvMockEmpty)
        btnAddQuestion = findViewById(R.id.btnAddMockQuestion)
        defaultEmptyText = tvEmpty.text?.toString().orEmpty()

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }

        adapter = MockQuestionAdapter(questions) { question ->
            showQuestionOptionsDialog(question)
        }
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter

        btnAddQuestion.visibility = View.GONE
        btnAddQuestion.setOnClickListener { showQuestionDialog(null) }

        observePermission()
        observeQuestions()
    }

    private fun isStaff(): Boolean {
        val role = currentUser?.role.orEmpty().trim().lowercase()
        return role == "professor" || role == "moderator"
    }

    private fun assignedSubject(): String {
        val assigned = currentUser?.assignedSubject.orEmpty().trim()
        if (assigned.isEmpty()) return ""
        return Subjects.ALL.firstOrNull { it.equals(assigned, ignoreCase = true) } ?: assigned
    }

    private fun canManageSubject(subject: String): Boolean {
        if (!isStaff()) return false
        val assigned = assignedSubject()
        if (assigned.isEmpty()) return false
        return assigned.equals(subject.trim(), ignoreCase = true)
    }

    private fun activeSubject(): String =
        if (isStaff()) assignedSubject() else requestedSubject

    private fun normalize(value: String): String =
        value.lowercase().filter { it.isLetterOrDigit() }

    private fun belongsToSubject(entry: QuestionEntry, subject: String): Boolean {
        val target = normalize(subject)
        if (target.isEmpty()) return false
        return normalize(entry.question.subject) == target ||
            normalize(entry.nodeSubject) == target
    }

    private fun observePermission() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid == null) {
            userLoaded = true
            applyFilter()
            return
        }

        userRegistration?.remove()
        userRegistration = FirebaseUtils.userDoc(uid).addSnapshotListener { snapshot, error ->
            if (isFinishing || isDestroyed) return@addSnapshotListener
            if (error != null || snapshot == null) {
                currentUser = null
                userLoaded = true
                btnAddQuestion.visibility = View.GONE
                adapter.canExpand = false
                applyFilter()
                return@addSnapshotListener
            }
            currentUser = snapshot.toObject(User::class.java)
            userLoaded = true
            val staff = isStaff()
            btnAddQuestion.visibility = if (staff) View.VISIBLE else View.GONE
            adapter.canExpand = staff
            applyFilter()
        }
    }

    private fun observeQuestions() {
        mocksRegistration?.remove()
        mocksRegistration = FirebaseUtils.mocksCol().addSnapshotListener { snapshot, error ->
            if (isFinishing || isDestroyed) return@addSnapshotListener
            if (error != null || snapshot == null) {
                Toast.makeText(
                    this,
                    "Couldn't load questions: ${error?.message.orEmpty()}",
                    Toast.LENGTH_LONG
                ).show()
                applyFilter()
                return@addSnapshotListener
            }

            val list = mutableListOf<QuestionEntry>()
            for (doc in snapshot.documents) {
                val subjectName = doc.getString("subject") ?: doc.id
                val raw = doc.get("questions") as? Map<*, *> ?: continue
                for ((key, value) in raw) {
                    val item = FirebaseUtils.parseMockQuestion(key.toString(), value) ?: continue
                    list.add(
                        QuestionEntry(
                            nodeSubject = subjectName,
                            question = item.copy(
                                subject = item.subject.ifBlank { subjectName },
                                questionId = item.questionId.ifBlank { key.toString() }
                            )
                        )
                    )
                }
            }
            allEntries = list
            applyFilter()
        }
    }

    private fun applyFilter() {
        val staff = isStaff()
        val scope = activeSubject()
        val noSubjectAssigned = staff && scope.isEmpty()

        val visible: List<MockQuestion> = when {
            !userLoaded -> emptyList()
            noSubjectAssigned -> emptyList()
            scope.isNotEmpty() -> allEntries
                .filter { belongsToSubject(it, scope) }
                .map { it.question }
            else -> allEntries.map { it.question }
        }

        questions.clear()
        questions.addAll(visible)
        adapter.notifyDataSetChanged()

        tvEmpty.text = when {
            noSubjectAssigned -> "No subject is assigned to your account"
            userLoaded && scope.isNotEmpty() -> "No $scope questions yet"
            else -> defaultEmptyText
        }
        updateEmptyState()
    }

    private fun updateEmptyState() {
        if (questions.isEmpty()) {
            recyclerView.visibility = View.GONE
            tvEmpty.visibility = View.VISIBLE
        } else {
            recyclerView.visibility = View.VISIBLE
            tvEmpty.visibility = View.GONE
        }
    }

    private fun showQuestionOptionsDialog(question: MockQuestion) {
        if (!canManageSubject(question.subject)) return

        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_long_press, null)
        dialogView.findViewById<TextView>(R.id.tvDialogTitle).text = "Question Options"
        dialogView.findViewById<TextView>(R.id.btnRename).text = "Edit"

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        dialogView.findViewById<View>(R.id.btnRename).setOnClickListener {
            dialog.dismiss()
            showQuestionDialog(question)
        }

        dialogView.findViewById<View>(R.id.btnDelete).setOnClickListener {
            dialog.dismiss()
            showDeleteQuestionDialog(question)
        }

        dialog.show()
    }

    private fun showDeleteQuestionDialog(question: MockQuestion) {
        if (!canManageSubject(question.subject)) return

        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_delete, null)
        dialogView.findViewById<TextView>(R.id.tvDialogTitle).text = "Delete Question"
        dialogView.findViewById<TextView>(R.id.tvDeleteMessage).text =
            "Are you sure you want to delete this question?"

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()

        dialogView.findViewById<View>(R.id.btnCancel).setOnClickListener { dialog.dismiss() }
        dialogView.findViewById<View>(R.id.btnDeleteConfirm).setOnClickListener {
            if (question.questionId.isBlank()) {
                Toast.makeText(this, "Failed: missing question id", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
                return@setOnClickListener
            }
            FirebaseUtils.mockDoc(question.subject)
                .update(FieldPath.of("questions", question.questionId), FieldValue.delete())
                .addOnSuccessListener {
                    Toast.makeText(this, "Question deleted", Toast.LENGTH_SHORT).show()
                }
                .addOnFailureListener {
                    Toast.makeText(this, "Failed: ${it.message}", Toast.LENGTH_SHORT).show()
                }
            dialog.dismiss()
        }

        dialog.show()
    }

    private fun showQuestionDialog(editing: MockQuestion?) {
        if (!isStaff()) {
            Toast.makeText(this, "Only your subject's moderator or professor can manage questions", Toast.LENGTH_LONG).show()
            return
        }

        val lockedSubject = editing?.subject ?: assignedSubject()
        if (lockedSubject.isEmpty()) {
            Toast.makeText(this, "No subject is assigned to your account", Toast.LENGTH_LONG).show()
            return
        }
        if (!canManageSubject(lockedSubject)) {
            Toast.makeText(this, "You can only manage questions of your assigned subject", Toast.LENGTH_LONG).show()
            return
        }

        val dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_add_mock_question, null)

        val titleView = ((dialogView as? ViewGroup)?.getChildAt(0) as? ViewGroup)?.getChildAt(0) as? TextView
        titleView?.text = if (editing != null) "Edit Mock Question" else "Add Mock Question"

        val spinnerSubject = dialogView.findViewById<Spinner>(R.id.spinnerMockSubject)
        val tvSubjectLocked = dialogView.findViewById<TextView>(R.id.tvMockSubjectLocked)
        val etQuestion = dialogView.findViewById<EditText>(R.id.etMockQuestion)
        val tvPhotoLabel = dialogView.findViewById<TextView>(R.id.tvMockPhotoLabel)
        val btnAddPhoto = dialogView.findViewById<TextView>(R.id.btnMockAddPhoto)
        val llPhotos = dialogView.findViewById<LinearLayout>(R.id.llMockPhotoPreviews)
        val btnCancel = dialogView.findViewById<TextView>(R.id.btnMockCancel)
        val btnSave = dialogView.findViewById<TextView>(R.id.btnMockSave)

        val radios = listOf<RadioButton>(
            dialogView.findViewById(R.id.rbMockOption1),
            dialogView.findViewById(R.id.rbMockOption2),
            dialogView.findViewById(R.id.rbMockOption3),
            dialogView.findViewById(R.id.rbMockOption4)
        )
        val optionFields = listOf<EditText>(
            dialogView.findViewById(R.id.etMockOption1),
            dialogView.findViewById(R.id.etMockOption2),
            dialogView.findViewById(R.id.etMockOption3),
            dialogView.findViewById(R.id.etMockOption4)
        )

        spinnerSubject.visibility = View.GONE
        tvSubjectLocked.visibility = View.VISIBLE
        tvSubjectLocked.text = if (editing != null) "Editing: $lockedSubject" else "Adding to: $lockedSubject"

        radios.forEachIndexed { index, radio ->
            radio.setOnClickListener {
                radios.forEachIndexed { other, otherRadio -> otherRadio.isChecked = other == index }
            }
        }

        pickedUris.clear()
        existingPhotos.clear()

        if (editing != null) {
            etQuestion.setText(editing.question)
            etQuestion.setSelection(etQuestion.text.length)
            optionFields.forEachIndexed { index, field ->
                field.setText(editing.options.getOrNull(index).orEmpty())
            }
            radios.forEachIndexed { index, radio -> radio.isChecked = index == editing.answerIndex }
            existingPhotos.addAll(editing.photos.take(MockQuestion.MAX_PHOTOS))
            btnSave.text = "Update"
        }

        fun refreshPhotos() {
            val combined: List<Any> = existingPhotos.toList() + pickedUris.toList()
            buildPhotoRow(llPhotos, combined) { index ->
                if (index < existingPhotos.size) {
                    existingPhotos.removeAt(index)
                } else {
                    val pickedIndex = index - existingPhotos.size
                    if (pickedIndex in pickedUris.indices) {
                        pickedUris.removeAt(pickedIndex)
                    }
                }
                onPhotosChanged?.invoke()
            }
            tvPhotoLabel.text = "Photos (${combined.size}/${MockQuestion.MAX_PHOTOS})"
            btnAddPhoto.visibility =
                if (combined.size >= MockQuestion.MAX_PHOTOS) View.GONE else View.VISIBLE
        }

        onPhotosChanged = { refreshPhotos() }
        refreshPhotos()

        val dialog = AlertDialog.Builder(this)
            .setView(dialogView)
            .create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        dialog.setOnDismissListener {
            onPhotosChanged = null
            pickedUris.clear()
            existingPhotos.clear()
        }

        btnAddPhoto.setOnClickListener {
            if (existingPhotos.size + pickedUris.size >= MockQuestion.MAX_PHOTOS) {
                Toast.makeText(this, "Maximum ${MockQuestion.MAX_PHOTOS} photos allowed", Toast.LENGTH_SHORT).show()
            } else {
                pickPhotosLauncher.launch("image/*")
            }
        }

        btnCancel.setOnClickListener { dialog.dismiss() }

        btnSave.setOnClickListener {
            val subject = lockedSubject
            val questionText = etQuestion.text.toString().trim()
            val options = optionFields.map { it.text.toString().trim() }
            val answerIndex = radios.indexOfFirst { it.isChecked }

            if (questionText.isEmpty()) {
                etQuestion.error = "Enter the question"
                return@setOnClickListener
            }
            if (options.any { it.isEmpty() }) {
                Toast.makeText(this, "Fill all ${MockQuestion.OPTION_COUNT} options", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (answerIndex < 0) {
                Toast.makeText(this, "Select the right answer", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            if (FirebaseUtils.currentUserId() == null) {
                Toast.makeText(this, "You must be signed in", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            if (!canManageSubject(subject)) {
                Toast.makeText(this, "You can only manage questions of your assigned subject", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            val keptPhotos = existingPhotos.toList()

            btnSave.isEnabled = false
            btnCancel.isEnabled = false
            btnAddPhoto.isEnabled = false
            btnSave.text = "Saving..."
            dialog.setCancelable(false)

            fun restore() {
                btnSave.isEnabled = true
                btnCancel.isEnabled = true
                btnAddPhoto.isEnabled = true
                btnSave.text = if (editing != null) "Update" else "Save"
                dialog.setCancelable(true)
            }

            uploadPhotos(
                uris = pickedUris.toList(),
                index = 0,
                uploaded = mutableListOf(),
                done = { urls ->
                    saveQuestion(
                        existingId = editing?.questionId?.ifBlank { null },
                        subject = subject,
                        questionText = questionText,
                        options = options,
                        answerIndex = answerIndex,
                        photos = keptPhotos + urls
                    ) { success, message ->
                        if (success) {
                            val text = if (editing != null) "Question updated" else "Question added to $subject"
                            Toast.makeText(this, text, Toast.LENGTH_SHORT).show()
                            dialog.dismiss()
                        } else {
                            restore()
                            Toast.makeText(this, "Couldn't save: ${message ?: "unknown error"}", Toast.LENGTH_LONG).show()
                        }
                    }
                },
                fail = { error ->
                    restore()
                    Toast.makeText(this, "Photo upload failed: $error", Toast.LENGTH_LONG).show()
                }
            )
        }

        dialog.show()
    }

    private fun uploadPhotos(
        uris: List<Uri>,
        index: Int,
        uploaded: MutableList<String>,
        done: (List<String>) -> Unit,
        fail: (String) -> Unit
    ) {
        if (index >= uris.size) {
            done(uploaded)
            return
        }
        UploadHelper.uploadImage(this, uris[index], object : UploadHelper.UploadCallback {
            override fun onSuccess(imageUrl: String) {
                runOnUiThread {
                    uploaded.add(imageUrl)
                    uploadPhotos(uris, index + 1, uploaded, done, fail)
                }
            }

            override fun onFailure(error: String) {
                runOnUiThread { fail(error) }
            }
        })
    }

    private fun saveQuestion(
        existingId: String?,
        subject: String,
        questionText: String,
        options: List<String>,
        answerIndex: Int,
        photos: List<String>,
        onResult: (Boolean, String?) -> Unit
    ) {
        val id = existingId ?: FirebaseUtils.newId()

        val question = MockQuestion(
            questionId = id,
            question = questionText,
            options = options,
            answerIndex = answerIndex,
            photos = photos,
            subject = subject
        )

        if (!question.validate()) {
            onResult(false, "Invalid question")
            return
        }

        val payload = mapOf(
            "subject" to subject,
            "questions" to mapOf(id to question)
        )

        FirebaseUtils.mockDoc(subject).set(payload, SetOptions.merge())
            .addOnSuccessListener { onResult(true, null) }
            .addOnFailureListener { onResult(false, it.message) }
    }

    override fun onDestroy() {
        super.onDestroy()
        userRegistration?.remove()
        userRegistration = null
        mocksRegistration?.remove()
        mocksRegistration = null
    }
}