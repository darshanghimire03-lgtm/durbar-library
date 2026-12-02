package com.doroi.plus2.feature.mock

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.data.model.MockSetConfig
import com.doroi.plus2.data.model.User
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.ListenerRegistration
import java.util.Locale

class MockSetsActivity : AppCompatActivity() {

    companion object {
        private const val EXTRA_SUBJECT = "subject"

        fun open(context: Context, subject: String) {
            val intent = Intent(context, MockSetsActivity::class.java)
            intent.putExtra(EXTRA_SUBJECT, subject)
            context.startActivity(intent)
        }
    }

    private lateinit var recyclerView: RecyclerView
    private lateinit var tvEmpty: TextView
    private lateinit var tvSubjectName: TextView
    private lateinit var ivAdd: ImageView
    private lateinit var adapter: SetAdapter

    private var subjectName = ""
    private var mocksRegistration: ListenerRegistration? = null
    private var userRegistration: ListenerRegistration? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_mock_sets)

        subjectName = intent.getStringExtra(EXTRA_SUBJECT).orEmpty()
        if (subjectName.isBlank()) {
            finish()
            return
        }

        tvSubjectName = findViewById(R.id.tvMockSetsSubject)
        recyclerView = findViewById(R.id.rvMockSets)
        tvEmpty = findViewById(R.id.tvMockSetsEmpty)
        ivAdd = findViewById(R.id.ivMockSetsAdd)

        tvSubjectName.text = subjectName
        findViewById<View>(R.id.btnMockSetsBack).setOnClickListener { finish() }

        ivAdd.visibility = View.GONE
        ivAdd.setOnClickListener { MockActivity.open(this, subjectName) }

        adapter = SetAdapter { setNumber ->
            val intent = Intent(this, TestActivity::class.java)
            intent.putExtra(TestActivity.EXTRA_SUBJECT, subjectName)
            intent.putExtra(TestActivity.EXTRA_SET_NUMBER, setNumber)
            startActivity(intent)
        }
        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter

        observeAddPermission()
        observeSets()
    }

    private fun canAddToThisSubject(user: User?): Boolean {
        val role = user?.role.orEmpty().trim().lowercase(Locale.ROOT)
        if (role != "professor" && role != "moderator") return false

        val assigned = user?.assignedSubject.orEmpty().trim()
        if (assigned.isEmpty()) return false

        return assigned.equals(subjectName.trim(), ignoreCase = true)
    }

    private fun observeAddPermission() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        if (uid == null) {
            ivAdd.visibility = View.GONE
            return
        }

        userRegistration = FirebaseUtils.userDoc(uid).addSnapshotListener { snapshot, error ->
            if (isFinishing || isDestroyed) return@addSnapshotListener
            if (error != null || snapshot == null) {
                ivAdd.visibility = View.GONE
                return@addSnapshotListener
            }
            val user = snapshot.toObject(User::class.java)
            ivAdd.visibility = if (canAddToThisSubject(user)) View.VISIBLE else View.GONE
        }
    }

    private fun observeSets() {
        mocksRegistration = FirebaseUtils.mocksCol().addSnapshotListener { snapshot, error ->
            if (isFinishing || isDestroyed) return@addSnapshotListener
            if (error != null || snapshot == null) {
                showSets(0)
                return@addSnapshotListener
            }

            var total = 0
            for (doc in snapshot.documents) {
                val name = doc.getString("subject") ?: doc.id
                if (name.trim().equals(subjectName.trim(), ignoreCase = true)) {
                    total += (doc.get("questions") as? Map<*, *>)?.size ?: 0
                }
            }

            showSets(total / MockSetConfig.QUESTIONS_PER_SET)
        }
    }

    private fun showSets(setCount: Int) {
        adapter.submit(setCount)
        tvEmpty.visibility = if (setCount == 0) View.VISIBLE else View.GONE
        recyclerView.visibility = if (setCount == 0) View.GONE else View.VISIBLE
    }

    override fun onDestroy() {
        super.onDestroy()
        mocksRegistration?.remove()
        mocksRegistration = null
        userRegistration?.remove()
        userRegistration = null
    }

    private class SetAdapter(
        private val onSetClick: (Int) -> Unit
    ) : RecyclerView.Adapter<SetAdapter.SetViewHolder>() {

        private var count = 0

        class SetViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val tvName: TextView = view.findViewById(R.id.tvSubjectName)
            val tvSubtitle: TextView = view.findViewById(R.id.tvSubjectSubtitle)
        }

        fun submit(newCount: Int) {
            if (newCount == count) return
            count = newCount
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SetViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_subject_card, parent, false)
            return SetViewHolder(view)
        }

        override fun onBindViewHolder(holder: SetViewHolder, position: Int) {
            val setNumber = position + 1
            holder.tvName.text = "Set $setNumber"
            holder.tvSubtitle.visibility = View.VISIBLE
            holder.tvSubtitle.text = "${MockSetConfig.QUESTIONS_PER_SET} questions"
            holder.itemView.setOnClickListener { onSetClick(setNumber) }
        }

        override fun getItemCount(): Int = count
    }
}