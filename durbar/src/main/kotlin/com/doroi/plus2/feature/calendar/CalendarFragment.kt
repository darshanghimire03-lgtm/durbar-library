package com.doroi.plus2.feature.calendar

import android.app.TimePickerDialog
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListPopupWindow
import android.widget.NumberPicker
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.doroi.plus2.R
import com.doroi.plus2.core.firebase.FirebaseUtils
import com.doroi.plus2.core.firebase.NotifyClient
import com.doroi.plus2.core.upload.UploadHelper
import com.doroi.plus2.data.model.BsDate
import com.doroi.plus2.data.model.BsMonthData
import com.doroi.plus2.data.model.CalendarDb
import com.doroi.plus2.data.model.CalendarEvent
import com.doroi.plus2.data.model.CalendarPermission
import com.doroi.plus2.data.model.CalendarType
import com.doroi.plus2.data.model.NationalDay
import com.doroi.plus2.data.model.NepaliMonths
import com.doroi.plus2.data.model.Subjects
import com.doroi.plus2.data.model.User
import com.doroi.plus2.data.model.dpPx
import com.doroi.plus2.data.model.formatClock
import com.doroi.plus2.data.repository.CalendarRepository
import com.doroi.plus2.ui.widget.TypeWheelView
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.button.MaterialButton
import com.google.firebase.firestore.ListenerRegistration
import java.util.Calendar
import java.util.Locale

class CalendarFragment : Fragment(R.layout.fragment_calendar) {

    private lateinit var tvMonthLabel: TextView
    private lateinit var tvMonthSub: TextView
    private lateinit var tvEventsEmpty: TextView
    private lateinit var tvSeeAll: TextView
    private lateinit var progress: ProgressBar
    private lateinit var ivAddEvent: ImageView
    private lateinit var dayAdapter: CalendarDayAdapter
    private lateinit var monthEventsAdapter: CalendarEventAdapter

    private var displayedYear = 0
    private var displayedMonth = 1
    private var todayBs: BsDate? = null
    private var canManage = false

    private val events = mutableListOf<CalendarEvent>()
    private var yearEvents: List<CalendarEvent> = emptyList()
    private var nationalDays: List<NationalDay> = emptyList()

    private var listenedYear = 0
    private var yearRegistration: ListenerRegistration? = null
    private var nationalRegistration: ListenerRegistration? = null
    private var userRegistration: ListenerRegistration? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var onPhotoPicked: ((Uri) -> Unit)? = null

    private val pickPhotoLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) onPhotoPicked?.invoke(uri)
    }

    companion object {
        private const val MAX_MONTH_EVENTS = 3

        private val NOTIFIED_TYPES = setOf(
            CalendarType.TEST,
            CalendarType.EXAM,
            CalendarType.SCHOOL_EVENT,
            CalendarType.VACATION
        )
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        tvMonthLabel = view.findViewById(R.id.tvMonthLabel)
        tvMonthSub = view.findViewById(R.id.tvMonthSub)
        tvEventsEmpty = view.findViewById(R.id.tvEventsEmpty)
        tvSeeAll = view.findViewById(R.id.tvSeeAll)
        progress = view.findViewById(R.id.progressCalendarLoading)
        ivAddEvent = view.findViewById(R.id.ivAddEventIcon)
        ivAddEvent.visibility = View.GONE
        tvSeeAll.visibility = View.GONE

        val rvGrid = view.findViewById<RecyclerView>(R.id.rvCalendarGrid)
        val rvEvents = view.findViewById<RecyclerView>(R.id.rvMonthEvents)

        dayAdapter = CalendarDayAdapter { cell -> showDayDialog(cell) }
        monthEventsAdapter = CalendarEventAdapter { event -> showEventDetail(event) }

        rvGrid.layoutManager = GridLayoutManager(requireContext(), 7)
        rvGrid.adapter = dayAdapter
        rvEvents.layoutManager = LinearLayoutManager(requireContext())
        rvEvents.adapter = monthEventsAdapter

        view.findViewById<View>(R.id.btnPrevMonth).setOnClickListener { changeMonth(-1) }
        view.findViewById<View>(R.id.btnNextMonth).setOnClickListener { changeMonth(1) }

        ivAddEvent.setOnClickListener {
            showEventDialog(null, displayedYear, displayedMonth, defaultDay())
        }

        tvSeeAll.setOnClickListener {
            SeeAllActivity.open(requireContext())
        }

        listenNationalDays()
        listenPermission()
        startCalendar()
    }

    private fun defaultDay(): Int {
        val today = todayBs
        return if (today != null && today.year == displayedYear && today.month == displayedMonth) {
            today.day
        } else {
            1
        }
    }

    private fun listenPermission() {
        val uid = FirebaseUtils.currentUserId() ?: return
        userRegistration = FirebaseUtils.userDoc(uid).addSnapshotListener { snapshot, error ->
            if (!isAdded) return@addSnapshotListener
            if (error != null || snapshot == null) {
                canManage = false
                ivAddEvent.visibility = View.GONE
                return@addSnapshotListener
            }
            val user = snapshot.toObject(User::class.java)
            canManage = CalendarPermission.canEdit(user)
            ivAddEvent.visibility = if (canManage) View.VISIBLE else View.GONE
        }
    }

    private fun listenNationalDays() {
        nationalRegistration = CalendarDb.nationalDoc().addSnapshotListener { snapshot, error ->
            if (!isAdded) return@addSnapshotListener
            if (error != null || snapshot == null) {
                Toast.makeText(
                    requireContext(),
                    "Calendar sync failed: ${error?.message.orEmpty()}",
                    Toast.LENGTH_SHORT
                ).show()
                return@addSnapshotListener
            }
            nationalDays = CalendarDb.parseNational(snapshot.data.orEmpty())
            render()
        }
    }

    private fun ensureYearListener(year: Int) {
        if (listenedYear == year) return

        yearRegistration?.remove()
        yearRegistration = null
        yearEvents = emptyList()
        listenedYear = year

        yearRegistration = CalendarDb.yearDoc(year).addSnapshotListener { snapshot, error ->
            if (!isAdded) return@addSnapshotListener
            if (error != null || snapshot == null) {
                Toast.makeText(
                    requireContext(),
                    "Calendar sync failed: ${error?.message.orEmpty()}",
                    Toast.LENGTH_SHORT
                ).show()
                return@addSnapshotListener
            }
            yearEvents = CalendarDb.parseYear(year, snapshot.data.orEmpty())
            render()
        }
    }

    private fun startCalendar() {
        val now = Calendar.getInstance()
        val estimate = now.get(Calendar.YEAR) +
            if (now.get(Calendar.MONTH) >= Calendar.APRIL) 57 else 56
        progress.visibility = View.VISIBLE
        loadCandidates(listOf(estimate, estimate - 1, estimate + 1), 0, null)
    }

    private fun loadCandidates(years: List<Int>, index: Int, fallback: Int?) {
        if (index >= years.size) {
            progress.visibility = View.GONE
            if (fallback != null) {
                show(fallback, 1)
            } else {
                Toast.makeText(requireContext(), "Failed to load calendar", Toast.LENGTH_SHORT).show()
            }
            return
        }
        CalendarRepository.loadYear(years[index]) { data ->
            if (!isAdded) return@loadYear
            if (data == null) {
                loadCandidates(years, index + 1, fallback)
                return@loadYear
            }
            val today = CalendarRepository.findToday()
            if (today != null) {
                todayBs = today
                progress.visibility = View.GONE
                show(today.year, today.month)
            } else {
                loadCandidates(years, index + 1, fallback ?: years[index])
            }
        }
    }

    private fun changeMonth(delta: Int) {
        if (displayedYear == 0) return
        var year = displayedYear
        var month = displayedMonth + delta
        if (month > 12) {
            month = 1
            year++
        } else if (month < 1) {
            month = 12
            year--
        }

        if (year == displayedYear) {
            show(year, month)
            return
        }

        progress.visibility = View.VISIBLE
        CalendarRepository.loadYear(year) { data ->
            if (!isAdded) return@loadYear
            progress.visibility = View.GONE
            if (data != null && data.containsKey(month)) {
                show(year, month)
            } else {
                Toast.makeText(
                    requireContext(),
                    "Calendar data for $year isn't available",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    private fun show(year: Int, month: Int) {
        displayedYear = year
        displayedMonth = month
        ensureYearListener(year)
        render()
    }

    private fun render() {
        if (displayedYear == 0) return
        val month = CalendarRepository.cachedYear(displayedYear)?.get(displayedMonth) ?: return

        events.clear()
        events.addAll(yearEvents)
        events.addAll(nationalDays.map { it.toEvent(displayedYear) })

        tvMonthLabel.text = "${NepaliMonths.name(displayedMonth)} $displayedYear"
        tvMonthSub.text = englishRange(month)

        val cells = mutableListOf<DayCell>()
        repeat(month.startWeekday) {
            cells.add(DayCell(0, 0, null, false, false, emptyList()))
        }
        for (day in 1..month.days) {
            val key = BsDate(displayedYear, displayedMonth, day).key()
            val dayEvents = events
                .filter { it.covers(key) }
                .sortedBy { it.resolveType().ordinal }
            cells.add(
                DayCell(
                    day = day,
                    key = key,
                    eng = month.adDays[day]?.day,
                    isToday = todayBs?.key() == key,
                    isSaturday = (month.startWeekday + day - 1) % 7 == 6,
                    events = dayEvents,
                    isSunday = (month.startWeekday + day - 1) % 7 == 0
                )
            )
        }
        dayAdapter.submit(cells)

        val first = displayedYear * 10000 + displayedMonth * 100 + 1
        val last = displayedYear * 10000 + displayedMonth * 100 + 32
        val monthEvents = events
            .filter { it.startKey <= last && maxOf(it.startKey, it.endKey) >= first }
            .sortedWith(compareBy<CalendarEvent> { it.startKey }.thenBy { it.resolveType().ordinal })

        val today = todayBs
        val isCurrentMonth = today != null &&
            today.year == displayedYear && today.month == displayedMonth

        val relevant = if (isCurrentMonth && today != null) {
            val todayKey = today.key()
            monthEvents.filter { maxOf(it.startKey, it.endKey) >= todayKey }
        } else {
            monthEvents
        }

        monthEventsAdapter.todayKey = today?.key()
        monthEventsAdapter.submit(relevant.take(MAX_MONTH_EVENTS))

        tvEventsEmpty.text = if (isCurrentMonth) {
            "No upcoming events this month"
        } else {
            "No events this month"
        }
        tvEventsEmpty.visibility = if (relevant.isEmpty()) View.VISIBLE else View.GONE
        tvSeeAll.visibility = if (events.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun englishRange(month: BsMonthData): String {
        val dates = month.adDays.toSortedMap().values.toList()
        if (dates.isEmpty()) return ""
        val first = dates.first()
        val last = dates.last()
        val firstName = NepaliMonths.ENGLISH_SHORT.getOrElse(first.month - 1) { "" }
        val lastName = NepaliMonths.ENGLISH_SHORT.getOrElse(last.month - 1) { "" }
        return when {
            first.year != last.year -> "$firstName ${first.year} - $lastName ${last.year}"
            first.month != last.month -> "$firstName - $lastName ${first.year}"
            else -> "$firstName ${first.year}"
        }
    }

    private fun formatMonthDay(month: Int, day: Int): String =
        "${NepaliMonths.name(month)} $day"

    private fun showDayDialog(cell: DayCell) {
        val context = requireContext()
        val month = CalendarRepository.cachedYear(displayedYear)?.get(displayedMonth)
        val ad = month?.adDays?.get(cell.day)
        val engText = ad?.let {
            " · ${NepaliMonths.ENGLISH_SHORT.getOrElse(it.month - 1) { "" }} ${it.day}"
        }.orEmpty()

        val view = layoutInflater.inflate(R.layout.dialog_day_events, null)
        val tvTitle = view.findViewById<TextView>(R.id.tvDayTitle)
        val tvSub = view.findViewById<TextView>(R.id.tvDaySub)
        val btnCloseIcon = view.findViewById<View>(R.id.btnDayCloseIcon)
        val rvDayEvents = view.findViewById<RecyclerView>(R.id.rvDayEvents)
        val tvEmpty = view.findViewById<TextView>(R.id.tvDayEmpty)
        val btnClose = view.findViewById<View>(R.id.btnDayClose)
        val btnAdd = view.findViewById<View>(R.id.btnDayAdd)

        tvTitle.text = "${NepaliMonths.name(displayedMonth)} ${cell.day}$engText"
        tvSub.text = when (cell.events.size) {
            0 -> "No events"
            1 -> "1 event"
            else -> "${cell.events.size} events"
        }

        val dialog = AlertDialog.Builder(context).setView(view).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        btnCloseIcon.setOnClickListener { dialog.dismiss() }
        btnClose.setOnClickListener { dialog.dismiss() }

        if (canManage) {
            btnAdd.visibility = View.VISIBLE
            btnAdd.setOnClickListener {
                dialog.dismiss()
                showEventDialog(null, displayedYear, displayedMonth, cell.day)
            }
        } else {
            btnAdd.visibility = View.GONE
        }

        if (cell.events.isEmpty()) {
            rvDayEvents.visibility = View.GONE
            tvEmpty.visibility = View.VISIBLE
        } else {
            tvEmpty.visibility = View.GONE
            rvDayEvents.visibility = View.VISIBLE
            rvDayEvents.layoutManager = LinearLayoutManager(context)

            val adapter = CalendarEventAdapter { event ->
                dialog.dismiss()
                showEventDetail(event)
            }
            adapter.todayKey = todayBs?.key()
            rvDayEvents.adapter = adapter
            adapter.submit(cell.events)

            if (cell.events.size > 3) {
                val params = rvDayEvents.layoutParams
                params.height = context.dpPx(320)
                rvDayEvents.layoutParams = params
            }
        }

        dialog.show()
    }

    private fun showEventDetail(event: CalendarEvent) {
        EventDetailDialog.show(
            context = requireContext(),
            event = event,
            canManage = canManage,
            onEdit = {
                val start = BsDate.fromKey(event.startKey)
                showEventDialog(event, start.year, start.month, start.day)
            },
            onDelete = { confirmDelete(event) }
        )
    }

    private fun confirmDelete(event: CalendarEvent) {
        if (!canManage) return

        val context = requireContext()
        val view = layoutInflater.inflate(R.layout.dialog_confirm_delete, null)
        val tvName = view.findViewById<TextView>(R.id.tvDeleteEventName)
        val btnCancel = view.findViewById<View>(R.id.btnDeleteCancel)
        val btnConfirm = view.findViewById<TextView>(R.id.btnDeleteConfirm)

        tvName.text = event.title

        val dialog = AlertDialog.Builder(context).setView(view).create()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)

        btnCancel.setOnClickListener { dialog.dismiss() }

        btnConfirm.setOnClickListener {
            if (!canManage) {
                dialog.dismiss()
                return@setOnClickListener
            }
            btnConfirm.isEnabled = false
            btnConfirm.text = "Deleting..."
            CalendarDb.remove(
                event.path,
                onSuccess = {
                    dialog.dismiss()
                    if (isAdded) {
                        Toast.makeText(requireContext(), "Event deleted", Toast.LENGTH_SHORT).show()
                    }
                },
                onFailure = { message ->
                    btnConfirm.isEnabled = true
                    btnConfirm.text = "Delete"
                    if (isAdded) {
                        Toast.makeText(
                            requireContext(),
                            "Couldn't delete: $message",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
            )
        }

        dialog.show()
    }

    private fun pickMonthDay(
        initialMonth: Int,
        initialDay: Int,
        year: Int,
        onPicked: (Int, Int) -> Unit
    ) {
        val context = requireContext()

        val monthPicker = NumberPicker(context)
        monthPicker.minValue = 1
        monthPicker.maxValue = 12
        monthPicker.displayedValues = NepaliMonths.NAMES.toTypedArray()
        monthPicker.value = initialMonth

        val dayPicker = NumberPicker(context)
        dayPicker.minValue = 1
        dayPicker.maxValue = CalendarRepository.monthLength(year, initialMonth) ?: 32
        dayPicker.value = initialDay.coerceAtMost(dayPicker.maxValue)

        monthPicker.setOnValueChangedListener { _, _, newMonth ->
            val max = CalendarRepository.monthLength(year, newMonth) ?: 32
            dayPicker.maxValue = max
            if (dayPicker.value > max) dayPicker.value = max
        }

        val row = LinearLayout(context)
        row.orientation = LinearLayout.HORIZONTAL
        row.setPadding(context.dpPx(16), context.dpPx(8), context.dpPx(16), context.dpPx(8))
        listOf(monthPicker, dayPicker).forEach { picker ->
            row.addView(
                picker,
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            )
        }

        AlertDialog.Builder(context)
            .setTitle("Select month and day")
            .setView(row)
            .setPositiveButton("OK") { _, _ ->
                onPicked(monthPicker.value, dayPicker.value)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun pickTime(initial: String, onPicked: (String) -> Unit) {
        val parts = initial.split(":")
        val hour = parts.getOrNull(0)?.toIntOrNull() ?: 9
        val minute = parts.getOrNull(1)?.toIntOrNull() ?: 0
        TimePickerDialog(
            requireContext(),
            { _, pickedHour, pickedMinute ->
                onPicked(String.format(Locale.US, "%02d:%02d", pickedHour, pickedMinute))
            },
            hour,
            minute,
            false
        ).show()
    }

    private fun showEventDialog(editing: CalendarEvent?, year: Int, month: Int, day: Int) {
        if (!canManage || year == 0) return

        val context = requireContext()
        val dialog = BottomSheetDialog(context, R.style.AddEventSheetDialog)
        val sheet = layoutInflater.inflate(R.layout.dialog_add_calendar, null)
        dialog.setContentView(sheet)
        dialog.behavior.skipCollapsed = true
        dialog.behavior.state = BottomSheetBehavior.STATE_EXPANDED
        dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        val tvDialogTitle = sheet.findViewById<TextView>(R.id.tvDialogTitle)
        val wheelType = sheet.findViewById<TypeWheelView>(R.id.wheelType)
        val layoutSubjects = sheet.findViewById<View>(R.id.layoutSubjects)
        val tvSubjectDropdown = sheet.findViewById<TextView>(R.id.tvSubjectDropdown)
        val layoutTitle = sheet.findViewById<View>(R.id.layoutTitle)
        val layoutMedia = sheet.findViewById<View>(R.id.layoutMedia)
        val layoutDescription = sheet.findViewById<View>(R.id.layoutDescription)
        val etTitle = sheet.findViewById<EditText>(R.id.etEventTitle)
        val etDescription = sheet.findViewById<EditText>(R.id.etEventDescription)
        val layoutDate = sheet.findViewById<View>(R.id.layoutDate)
        val tvStartDate = sheet.findViewById<TextView>(R.id.tvStartDate)
        val layoutRange = sheet.findViewById<View>(R.id.layoutRange)
        val tvRangeStart = sheet.findViewById<TextView>(R.id.tvRangeStart)
        val tvRangeEnd = sheet.findViewById<TextView>(R.id.tvRangeEnd)
        val layoutTime = sheet.findViewById<View>(R.id.layoutTime)
        val tvStartTime = sheet.findViewById<TextView>(R.id.tvStartTime)
        val tvEndTime = sheet.findViewById<TextView>(R.id.tvEndTime)
        val layoutPhoto = sheet.findViewById<View>(R.id.layoutPhoto)
        val framePhoto = sheet.findViewById<View>(R.id.framePhoto)
        val ivPickedPhoto = sheet.findViewById<ImageView>(R.id.ivPickedPhoto)
        val layoutPhotoHint = sheet.findViewById<View>(R.id.layoutPhotoHint)
        val btnSave = sheet.findViewById<MaterialButton>(R.id.btnSaveEvent)

        var type = editing?.resolveType() ?: CalendarType.FESTIVAL

        var date = if (editing != null) BsDate.fromKey(editing.startKey) else BsDate(year, month, day)
        val eventYear = date.year

        val editStart = if (editing != null) BsDate.fromKey(editing.startKey) else null
        val editEnd = if (editing != null) BsDate.fromKey(maxOf(editing.startKey, editing.endKey)) else null
        var rangeStartMonth = editStart?.month ?: month
        var rangeStartDay = editStart?.day ?: day
        var rangeEndMonth = editEnd?.month ?: month
        var rangeEndDay = editEnd?.day ?: day

        var startTime = editing?.startTime.orEmpty()
        var endTime = editing?.endTime.orEmpty()
        var photoUrl = editing?.photoUrl.orEmpty()
        var pickedPhotoUri: Uri? = null
        val selectedSubjects = mutableListOf<String>()
        if (editing != null) selectedSubjects.addAll(editing.subjects)

        val saveLabel = if (editing != null) "Update event" else "Save event"
        tvDialogTitle.text = if (editing != null) "Edit event" else "Add event"
        btnSave.text = saveLabel

        if (editing != null) {
            etTitle.setText(editing.title)
            etDescription.setText(editing.description)
        }

        CalendarRepository.loadYear(eventYear) { }

        fun renderSubjects() {
            tvSubjectDropdown.text =
                if (selectedSubjects.isEmpty()) "Subject" else selectedSubjects.joinToString(", ")
        }

        fun renderDates() {
            tvStartDate.text = formatMonthDay(date.month, date.day)
            tvRangeStart.text = formatMonthDay(rangeStartMonth, rangeStartDay)
            tvRangeEnd.text = formatMonthDay(rangeEndMonth, rangeEndDay)
            tvStartTime.text = if (startTime.isBlank()) "Select time" else formatClock(startTime)
            tvEndTime.text = if (endTime.isBlank()) "Select time" else formatClock(endTime)
        }

        fun renderPhoto() {
            val uri = pickedPhotoUri
            when {
                uri != null -> {
                    ivPickedPhoto.visibility = View.VISIBLE
                    layoutPhotoHint.visibility = View.GONE
                    Glide.with(this).load(uri).centerCrop().into(ivPickedPhoto)
                }
                photoUrl.isNotBlank() -> {
                    ivPickedPhoto.visibility = View.VISIBLE
                    layoutPhotoHint.visibility = View.GONE
                    Glide.with(this).load(photoUrl).centerCrop().into(ivPickedPhoto)
                }
                else -> {
                    ivPickedPhoto.visibility = View.GONE
                    layoutPhotoHint.visibility = View.VISIBLE
                }
            }
        }

        fun applyMediaLayout(usesPhoto: Boolean, squareDescription: Boolean) {
            val params = layoutDescription.layoutParams as ConstraintLayout.LayoutParams
            params.startToEnd = ConstraintLayout.LayoutParams.UNSET
            params.startToStart =
                if (usesPhoto) R.id.guideMediaMid else ConstraintLayout.LayoutParams.PARENT_ID
            params.marginStart = if (usesPhoto) context.dpPx(6) else 0
            params.height =
                if (squareDescription) 0 else ViewGroup.LayoutParams.WRAP_CONTENT
            params.dimensionRatio = if (squareDescription) "H,1:1" else null
            layoutDescription.layoutParams = params

            val inputParams = etDescription.layoutParams
            inputParams.height =
                if (squareDescription) ViewGroup.LayoutParams.MATCH_PARENT
                else ViewGroup.LayoutParams.WRAP_CONTENT
            etDescription.layoutParams = inputParams
        }

        fun applyType() {
            val usesSubjects = type == CalendarType.TEST || type == CalendarType.EXAM
            val usesText = !usesSubjects
            val usesPhoto = type == CalendarType.FESTIVAL || type == CalendarType.NATIONAL_DAY
            val squareDescription = usesPhoto || type == CalendarType.VACATION

            if (type == CalendarType.EXAM && selectedSubjects.size > 1) {
                val first = selectedSubjects.first()
                selectedSubjects.clear()
                selectedSubjects.add(first)
            }

            layoutSubjects.visibility = if (usesSubjects) View.VISIBLE else View.GONE
            layoutTitle.visibility = if (usesText) View.VISIBLE else View.GONE
            layoutDate.visibility = if (type == CalendarType.VACATION) View.GONE else View.VISIBLE
            layoutRange.visibility = if (type == CalendarType.VACATION) View.VISIBLE else View.GONE
            layoutTime.visibility = if (type == CalendarType.EXAM) View.VISIBLE else View.GONE
            layoutMedia.visibility = if (usesText) View.VISIBLE else View.GONE
            layoutPhoto.visibility = if (usesPhoto) View.VISIBLE else View.GONE
            layoutDescription.visibility = if (usesText) View.VISIBLE else View.GONE

            applyMediaLayout(usesPhoto, squareDescription)

            renderSubjects()
            renderDates()
            renderPhoto()
        }

        val allTypes = CalendarType.values().toList()
        wheelType.setItems(allTypes.map { it.label }, allTypes.indexOf(type))
        wheelType.setAccent(type.color)
        wheelType.onSelected = { index ->
            type = allTypes[index]
            wheelType.setAccent(type.color)
            applyType()
        }
        applyType()

        tvSubjectDropdown.setOnClickListener {
            if (type == CalendarType.EXAM) {
                val popup = ListPopupWindow(context)
                popup.anchorView = tvSubjectDropdown
                popup.setAdapter(
                    ArrayAdapter(context, android.R.layout.simple_list_item_1, Subjects.CALENDAR)
                )
                popup.width = tvSubjectDropdown.width
                popup.isModal = true
                popup.setOnItemClickListener { _, _, position, _ ->
                    selectedSubjects.clear()
                    selectedSubjects.add(Subjects.CALENDAR[position])
                    renderSubjects()
                    popup.dismiss()
                }
                popup.show()
            } else {
                val names = Subjects.CALENDAR.toTypedArray()
                val checked = BooleanArray(names.size) { selectedSubjects.contains(names[it]) }
                AlertDialog.Builder(context)
                    .setTitle("Subject")
                    .setMultiChoiceItems(names, checked) { _, which, isChecked ->
                        checked[which] = isChecked
                    }
                    .setPositiveButton("Done") { _, _ ->
                        selectedSubjects.clear()
                        names.forEachIndexed { index, name ->
                            if (checked[index]) selectedSubjects.add(name)
                        }
                        renderSubjects()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        }

        tvStartDate.setOnClickListener {
            val pickYear = if (type == CalendarType.NATIONAL_DAY) displayedYear else date.year
            pickMonthDay(date.month, date.day, pickYear) { pickedMonth, pickedDay ->
                date = BsDate(date.year, pickedMonth, pickedDay)
                renderDates()
            }
        }

        tvRangeStart.setOnClickListener {
            pickMonthDay(rangeStartMonth, rangeStartDay, eventYear) { pickedMonth, pickedDay ->
                rangeStartMonth = pickedMonth
                rangeStartDay = pickedDay
                renderDates()
            }
        }

        tvRangeEnd.setOnClickListener {
            pickMonthDay(rangeEndMonth, rangeEndDay, eventYear) { pickedMonth, pickedDay ->
                rangeEndMonth = pickedMonth
                rangeEndDay = pickedDay
                renderDates()
            }
        }

        tvStartTime.setOnClickListener {
            pickTime(startTime) { picked ->
                startTime = picked
                renderDates()
            }
        }

        tvEndTime.setOnClickListener {
            pickTime(endTime.ifBlank { startTime }) { picked ->
                endTime = picked
                renderDates()
            }
        }

        framePhoto.setOnClickListener {
            onPhotoPicked = { uri ->
                pickedPhotoUri = uri
                renderPhoto()
            }
            pickPhotoLauncher.launch("image/*")
        }

        fun validate(): String? {
            val title = etTitle.text.toString().trim()
            return when (type) {
                CalendarType.TEST ->
                    if (selectedSubjects.isEmpty()) "Choose a subject" else null
                CalendarType.EXAM -> when {
                    selectedSubjects.isEmpty() -> "Choose a subject"
                    startTime.isBlank() -> "Select the starting time"
                    endTime.isBlank() -> "Select the ending time"
                    endTime <= startTime -> "Ending time must be after the starting time"
                    else -> null
                }
                CalendarType.FESTIVAL, CalendarType.NATIONAL_DAY -> when {
                    title.isEmpty() -> "Enter a title"
                    pickedPhotoUri == null && photoUrl.isBlank() -> "Upload a photo"
                    else -> null
                }
                CalendarType.SCHOOL_EVENT, CalendarType.HOLIDAY ->
                    if (title.isEmpty()) "Enter a title" else null
                CalendarType.VACATION -> when {
                    title.isEmpty() -> "Enter a title"
                    rangeEndMonth * 100 + rangeEndDay < rangeStartMonth * 100 + rangeStartDay ->
                        "End must be after the start"
                    else -> null
                }
            }
        }

        fun saveEvent(finalPhotoUrl: String) {
            val id = editing?.id ?: CalendarDb.newId()

            val startKey: Int
            val endKey: Int
            when (type) {
                CalendarType.VACATION -> {
                    startKey = BsDate(eventYear, rangeStartMonth, rangeStartDay).key()
                    endKey = BsDate(eventYear, rangeEndMonth, rangeEndDay).key()
                }
                CalendarType.NATIONAL_DAY -> {
                    startKey = BsDate(displayedYear, date.month, date.day).key()
                    endKey = startKey
                }
                else -> {
                    startKey = date.key()
                    endKey = startKey
                }
            }

            val usesSubjects = type == CalendarType.TEST || type == CalendarType.EXAM
            val usesText = type != CalendarType.TEST && type != CalendarType.EXAM
            val usesPhoto = type == CalendarType.FESTIVAL || type == CalendarType.NATIONAL_DAY

            val event = CalendarEvent(
                id = id,
                type = type.key,
                title = if (usesText) etTitle.text.toString().trim() else "",
                description = if (usesText) etDescription.text.toString().trim() else "",
                subjects = if (usesSubjects) selectedSubjects.toList() else emptyList(),
                startTime = if (type == CalendarType.EXAM) startTime else "",
                endTime = if (type == CalendarType.EXAM) endTime else "",
                photoUrl = if (usesPhoto) finalPhotoUrl else "",
                startKey = startKey,
                endKey = endKey
            )

            val isNewEvent = editing == null

            CalendarDb.save(
                event,
                editing?.path,
                onSuccess = {
                    if (isNewEvent && event.resolveType() in NOTIFIED_TYPES) {
                        val startDate = BsDate.fromKey(event.startKey)
                        NotifyClient.notifyEvent(
                            startDate.year,
                            startDate.month,
                            event.type,
                            event.id
                        )
                    }
                    Toast.makeText(
                        context,
                        if (editing != null) "Event updated" else "Event added",
                        Toast.LENGTH_SHORT
                    ).show()
                    dialog.dismiss()
                },
                onFailure = { message ->
                    btnSave.isEnabled = true
                    btnSave.text = saveLabel
                    Toast.makeText(context, "Couldn't save: $message", Toast.LENGTH_LONG).show()
                }
            )
        }

        btnSave.setOnClickListener {
            if (!canManage) {
                Toast.makeText(context, "Only professors and captains can edit the calendar", Toast.LENGTH_SHORT).show()
                dialog.dismiss()
                return@setOnClickListener
            }

            val error = validate()
            if (error != null) {
                Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            btnSave.isEnabled = false

            val uri = pickedPhotoUri
            val usesPhoto = type == CalendarType.FESTIVAL || type == CalendarType.NATIONAL_DAY
            if (usesPhoto && uri != null) {
                btnSave.text = "Uploading photo..."
                UploadHelper.uploadImage(context, uri, object : UploadHelper.UploadCallback {
                    override fun onSuccess(imageUrl: String) {
                        mainHandler.post {
                            if (!isAdded) return@post
                            photoUrl = imageUrl
                            pickedPhotoUri = null
                            saveEvent(imageUrl)
                        }
                    }

                    override fun onFailure(error: String) {
                        mainHandler.post {
                            if (!isAdded) return@post
                            btnSave.isEnabled = true
                            btnSave.text = saveLabel
                            Toast.makeText(context, "Photo upload failed: $error", Toast.LENGTH_LONG).show()
                        }
                    }
                })
            } else {
                saveEvent(photoUrl)
            }
        }

        dialog.show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        yearRegistration?.remove()
        yearRegistration = null
        listenedYear = 0
        nationalRegistration?.remove()
        nationalRegistration = null
        userRegistration?.remove()
        userRegistration = null
    }
}