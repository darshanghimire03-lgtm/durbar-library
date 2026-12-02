package com.doroi.plus2.feature.mock

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.data.model.MockSetConfig
import com.doroi.plus2.data.model.Subjects
import com.google.firebase.firestore.ListenerRegistration

data class MockSubjectItem(val name: String, val setCount: Int)

class MockFragment : Fragment(R.layout.fragment_mock) {

    private lateinit var recyclerView: RecyclerView
    private lateinit var tvMockTitle: TextView
    private lateinit var tvMockSubtitle: TextView
    private lateinit var subjectAdapter: MockSubjectAdapter

    private var mocksRegistration: ListenerRegistration? = null

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        tvMockTitle = view.findViewById(R.id.tvMockTitle)
        tvMockSubtitle = view.findViewById(R.id.tvMockSubtitle)
        recyclerView = view.findViewById(R.id.rvMock)

        tvMockTitle.text = "Mock Tests"
        tvMockSubtitle.text = "All subjects"

        subjectAdapter = MockSubjectAdapter { subject ->
            MockSetsActivity.open(requireContext(), subject.name)
        }
        recyclerView.layoutManager = LinearLayoutManager(requireContext())
        recyclerView.adapter = subjectAdapter
        subjectAdapter.submit(Subjects.ALL.map { MockSubjectItem(it, 0) })

        observeSets()
    }

    private fun observeSets() {
        mocksRegistration = FirebaseUtils.mocksCol().addSnapshotListener { snapshot, error ->
            if (!isAdded || view == null) return@addSnapshotListener

            if (error != null || snapshot == null) {
                subjectAdapter.submit(Subjects.ALL.map { MockSubjectItem(it, 0) })
                return@addSnapshotListener
            }

            val counts = HashMap<String, Int>()
            for (doc in snapshot.documents) {
                val name = doc.getString("subject") ?: doc.id
                val total = (doc.get("questions") as? Map<*, *>)?.size ?: 0
                counts[name] = (counts[name] ?: 0) + total
            }

            subjectAdapter.submit(
                Subjects.ALL.map {
                    MockSubjectItem(it, (counts[it] ?: 0) / MockSetConfig.QUESTIONS_PER_SET)
                }
            )
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        mocksRegistration?.remove()
        mocksRegistration = null
    }

    private class MockSubjectAdapter(
        private val onSubjectClick: (MockSubjectItem) -> Unit
    ) : RecyclerView.Adapter<MockSubjectAdapter.SubjectViewHolder>() {

        private var items: List<MockSubjectItem> = emptyList()

        class SubjectViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val tvName: TextView = view.findViewById(R.id.tvSubjectName)
            val tvSubtitle: TextView = view.findViewById(R.id.tvSubjectSubtitle)
        }

        fun submit(newItems: List<MockSubjectItem>) {
            if (newItems == items) return
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SubjectViewHolder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_subject_card, parent, false)
            return SubjectViewHolder(view)
        }

        override fun onBindViewHolder(holder: SubjectViewHolder, position: Int) {
            val item = items[position]
            holder.tvName.text = item.name
            holder.tvSubtitle.visibility = View.VISIBLE
            holder.tvSubtitle.text = when (item.setCount) {
                0 -> "No sets yet"
                1 -> "1 set"
                else -> "${item.setCount} sets"
            }
            holder.itemView.setOnClickListener { onSubjectClick(item) }
        }

        override fun getItemCount(): Int = items.size
    }
}