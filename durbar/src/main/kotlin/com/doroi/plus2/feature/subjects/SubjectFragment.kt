package com.doroi.plus2.feature.subjects

import android.content.Intent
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
import com.doroi.plus2.data.model.Subjects
import com.google.firebase.firestore.ListenerRegistration

data class SubjectItem(val name: String)

class SubjectFragment : Fragment() {

    private lateinit var recyclerView: RecyclerView
    private lateinit var tvSubjectsSubtitle: TextView
    private lateinit var subjectAdapter: SubjectListAdapter

    private val subjects = Subjects.ALL.map { SubjectItem(it) }
    private val unitRegistrations = ArrayList<ListenerRegistration>()

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        return inflater.inflate(R.layout.fragment_subject, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        recyclerView = view.findViewById(R.id.rvSubjects)
        tvSubjectsSubtitle = view.findViewById(R.id.tvSubjectsSubtitle)
        tvSubjectsSubtitle.text = "All subjects"

        subjectAdapter = SubjectListAdapter(subjects) { subject ->
            val intent = Intent(requireContext(), UnitActivity::class.java)
            intent.putExtra("subjectName", subject.name)
            intent.putExtra("subjectKey", FirebaseUtils.sanitizeKey(subject.name))
            startActivity(intent)
        }

        recyclerView.layoutManager = LinearLayoutManager(requireContext())
        recyclerView.adapter = subjectAdapter

        observeUnitCounts()
    }

    private fun observeUnitCounts() {
        subjects.forEach { subject ->
            val registration = FirebaseUtils.unitsCol(subject.name)
                .addSnapshotListener { snapshot, error ->
                    if (!isAdded || view == null) return@addSnapshotListener
                    if (error != null || snapshot == null) return@addSnapshotListener
                    subjectAdapter.setUnitCount(subject.name, snapshot.size())
                }
            unitRegistrations.add(registration)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        unitRegistrations.forEach { it.remove() }
        unitRegistrations.clear()
    }
}

class SubjectListAdapter(
    private val subjects: List<SubjectItem>,
    private val onSubjectClick: (SubjectItem) -> Unit
) : RecyclerView.Adapter<SubjectListAdapter.SubjectViewHolder>() {

    private val unitCounts = HashMap<String, Int>()

    class SubjectViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvSubjectName: TextView = view.findViewById(R.id.tvSubjectName)
        val tvSubjectSubtitle: TextView = view.findViewById(R.id.tvSubjectSubtitle)
    }

    fun setUnitCount(subjectName: String, count: Int) {
        if (unitCounts[subjectName] == count) return
        unitCounts[subjectName] = count
        val index = subjects.indexOfFirst { it.name == subjectName }
        if (index != -1) notifyItemChanged(index)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SubjectViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_subject_card, parent, false)
        return SubjectViewHolder(view)
    }

    override fun onBindViewHolder(holder: SubjectViewHolder, position: Int) {
        val subject = subjects[position]
        holder.tvSubjectName.text = subject.name

        val count = unitCounts[subject.name]
        if (count == null) {
            holder.tvSubjectSubtitle.visibility = View.INVISIBLE
        } else {
            holder.tvSubjectSubtitle.visibility = View.VISIBLE
            holder.tvSubjectSubtitle.text = if (count == 1) "1 unit" else "$count units"
        }

        holder.itemView.setOnClickListener { onSubjectClick(subject) }
    }

    override fun getItemCount(): Int = subjects.size
}