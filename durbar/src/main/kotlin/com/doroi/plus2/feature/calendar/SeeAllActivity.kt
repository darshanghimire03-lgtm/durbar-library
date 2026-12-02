package com.doroi.plus2.feature.calendar

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.data.model.CalendarDb
import com.doroi.plus2.data.model.CalendarEvent
import com.doroi.plus2.data.model.NationalDay
import com.doroi.plus2.data.repository.CalendarRepository
import com.google.firebase.firestore.ListenerRegistration

class SeeAllActivity : AppCompatActivity() {

    companion object {
        fun open(context: Context) {
            context.startActivity(Intent(context, SeeAllActivity::class.java))
        }
    }

    private lateinit var recyclerView: RecyclerView
    private lateinit var tvEmpty: TextView
    private lateinit var tvCount: TextView
    private lateinit var progress: ProgressBar
    private lateinit var adapter: CalendarEventAdapter
    private lateinit var layoutManager: LinearLayoutManager

    private var eventsRegistration: ListenerRegistration? = null
    private var scrolledToUpcoming = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_see_all)

        findViewById<View>(R.id.btnSeeAllBack).setOnClickListener { finish() }

        recyclerView = findViewById(R.id.rvAllEvents)
        tvEmpty = findViewById(R.id.tvAllEventsEmpty)
        tvCount = findViewById(R.id.tvAllEventsCount)
        progress = findViewById(R.id.progressAllEvents)

        adapter = CalendarEventAdapter { event -> showEventDetail(event) }
        layoutManager = LinearLayoutManager(this)
        recyclerView.layoutManager = layoutManager
        recyclerView.adapter = adapter

        progress.visibility = View.VISIBLE
        listenEvents()
    }

    private fun listenEvents() {
        eventsRegistration = FirebaseUtils.calendarCol().addSnapshotListener { snapshot, error ->
            if (error != null || snapshot == null) {
                progress.visibility = View.GONE
                tvEmpty.text = "Couldn't load events"
                tvEmpty.visibility = View.VISIBLE
                return@addSnapshotListener
            }

            val list = mutableListOf<CalendarEvent>()
            var latestYear = 0
            var national: List<NationalDay> = emptyList()

            for (doc in snapshot.documents) {
                val key = doc.id
                val data = doc.data ?: continue
                if (key == CalendarDb.NATIONAL_NODE) {
                    national = CalendarDb.parseNational(data)
                    continue
                }
                val year = key.toIntOrNull() ?: continue
                latestYear = maxOf(latestYear, year)
                list.addAll(CalendarDb.parseYear(year, data))
            }

            val nationalYear = CalendarRepository.findToday()?.year ?: latestYear
            if (nationalYear > 0) {
                list.addAll(national.map { it.toEvent(nationalYear) })
            }

            list.sortWith(
                compareBy<CalendarEvent> { it.startKey }
                    .thenBy { it.resolveType().ordinal }
            )

            progress.visibility = View.GONE
            adapter.submit(list)
            tvEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
            tvCount.text = if (list.size == 1) "1 event" else "${list.size} events"
            tvCount.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE

            if (!scrolledToUpcoming && list.isNotEmpty()) {
                scrolledToUpcoming = true
                val todayKey = CalendarRepository.findToday()?.key()
                if (todayKey != null) {
                    val index = list.indexOfFirst { maxOf(it.startKey, it.endKey) >= todayKey }
                    if (index > 0) {
                        recyclerView.post {
                            layoutManager.scrollToPositionWithOffset(index, 0)
                        }
                    }
                }
            }
        }
    }

    private fun showEventDetail(event: CalendarEvent) {
        EventDetailDialog.show(
            context = this,
            event = event,
            canManage = false,
            onEdit = {},
            onDelete = {}
        )
    }

    override fun onDestroy() {
        eventsRegistration?.remove()
        eventsRegistration = null
        super.onDestroy()
    }
}