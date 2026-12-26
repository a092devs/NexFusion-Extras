package io.github.a092devs.nexfusion.extras.whatsapp

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.content.res.Resources
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.Menu
import android.view.MenuItem
import android.view.View
import io.github.a092devs.nexfusion.extras.common.DialogLayoutHelper
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import io.github.a092devs.nexfusion.PatcherLog
import io.github.a092devs.nexfusion.compat.XC_MethodHook
import io.github.a092devs.nexfusion.compat.XposedBridge
import io.github.a092devs.nexfusion.compat.XposedHelpers
import io.github.a092devs.nexfusion.extras.patches.R
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.system.exitProcess

internal object WhatsAppPrefs {
    private const val PREF_NAME = "nexfusion_whatsapp_prefs"
    private const val UI_PREFIX = "ui_"
    @Volatile private var prefs: SharedPreferences? = null
    private val managerEnabledPatches = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    fun init(context: Context): SharedPreferences {
        return prefs ?: (context.applicationContext ?: context)
            .getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .also { prefs = it }
    }

    fun getBool(context: Context, key: String, default: Boolean): Boolean {
        val sp = init(context)
        val uiKey = "$UI_PREFIX$key"
        return if (sp.contains(uiKey)) sp.getBoolean(uiKey, default) else managerEnabledPatches.contains(key)
    }

    fun markPatchEnabled(context: Context, key: String) {
        managerEnabledPatches.add(key)
    }

    fun getString(context: Context, key: String, default: String): String {
        val sp = init(context)
        return sp.getString("$UI_PREFIX$key", default) ?: default
    }

    fun putString(context: Context, key: String, value: String) {
        init(context).edit().putString("$UI_PREFIX$key", value).apply()
    }
}

internal object WhatsAppSettingsInjector {
    private val installed = AtomicBoolean(false)
    @Volatile
    private var bundleApkPath: String? = null

    fun ensureHooked(classLoader: ClassLoader, apkPath: String? = null) {
        if (!apkPath.isNullOrBlank()) bundleApkPath = apkPath
        if (!installed.compareAndSet(false, true)) return
        runCatching {
            val homeClasses = listOfNotNull(
                XposedHelpers.findClassIfExists("com.whatsapp.home.ui.HomeActivity", classLoader),
                XposedHelpers.findClassIfExists("com.whatsapp.HomeActivity", classLoader),
                XposedHelpers.findClassIfExists("com.whatsapp.w4b.home.ui.HomeActivity", classLoader),
                XposedHelpers.findClassIfExists("com.whatsapp.w4b.HomeActivity", classLoader),
            ).distinct()
            val menuHook = object : XC_MethodHook() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val activity = param.thisObject as? Activity ?: return
                    val menu = param.args.firstOrNull() as? Menu ?: return
                    if (menu.findItem(0x7F901001) != null) return
                    val item = menu.add(0, 0x7F901001, 9999, "NexFusion")
                    item.setShowAsAction(MenuItem.SHOW_AS_ACTION_NEVER)
                    item.setOnMenuItemClickListener {
                        showSettingsDialog(activity)
                        true
                    }
                }
            }
            for (homeClass in homeClasses) {
                XposedBridge.hookAllMethods(homeClass, "onCreateOptionsMenu", menuHook)
                XposedBridge.hookAllMethods(homeClass, "onPrepareOptionsMenu", menuHook)
            }
        }.onFailure { PatcherLog.error(it) { "WhatsApp: Settings injection failed" } }
    }

    private fun dp(ctx: Context, v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, ctx.resources.displayMetrics).toInt()

    fun showScheduleComposer(
        hostAct: Activity,
        prefillTarget: String = "",
        prefillName: String = "",
        prefillMessage: String = "",
        prefillTriggerAtMs: Long? = null,
        editingId: String? = null,
        onDone: () -> Unit = {},
    ) {
        val hPalette = DialogLayoutHelper.appNativePalette(
            context = hostAct,
            bgLight = 0xFFFFFFFF.toInt(),
            bgDark = 0xFF0B141A.toInt(),
            cardLight = 0xFFF2F4F7.toInt(),
            cardDark = 0xFF1F2C34.toInt(),
            headerLight = 0xFF075E54.toInt(),
            headerDark = 0xFF1F2C34.toInt(),
            textPriLight = 0xFF111B21.toInt(),
            textPriDark = 0xFFE9EDEF.toInt(),
            textSecLight = 0xFF667781.toInt(),
            textSecDark = 0xFF8696A0.toInt(),
            accentLight = 0xFF00A884.toInt(),
            accentDark = 0xFF00A884.toInt(),
            dividerLight = 0x1F000000,
            dividerDark = 0x24FFFFFF,
        )
        val dCard = LinearLayout(hostAct).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(hostAct, 20f), dp(hostAct, 18f), dp(hostAct, 20f), dp(hostAct, 16f))
            background = GradientDrawable().apply {
                setColor(hPalette.bgColor)
                cornerRadius = dp(hostAct, 20f).toFloat()
                setStroke(dp(hostAct, 1f).coerceAtLeast(1), hPalette.dividerColor)
            }
        }
        dCard.addView(TextView(hostAct).apply {
            text = if (editingId != null) "Edit Scheduled Message" else "Schedule WhatsApp Message"
            textSize = DialogLayoutHelper.resolveThemeTextSizeSp(hostAct, android.R.attr.textAppearanceMedium, 16f)
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(hPalette.textPrimary)
        })
        dCard.addView(TextView(hostAct).apply {
            text = "Keep WhatsApp in recent apps (battery optimization off) for on-time delivery."
            textSize = DialogLayoutHelper.resolveThemeTextSizeSp(hostAct, android.R.attr.textAppearanceSmall, 12f)
            setTextColor(hPalette.textSecondary)
            setPadding(0, dp(hostAct, 2f), 0, dp(hostAct, 10f))
        })

        val hasPrefilledChat = prefillTarget.contains("@") || prefillTarget.filter { it.isDigit() }.length >= 6
        var resolvedTarget = prefillTarget
        var resolvedName = prefillName.ifBlank { prefillTarget.substringBefore('@') }

        val targetRow = LinearLayout(hostAct).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val phoneInput = android.widget.EditText(hostAct).apply {
            hint = "Phone number or pick a contact"
            setText(
                if (prefillTarget.contains("@")) {
                    resolvedName.ifBlank { prefillTarget.substringBefore('@') }
                } else {
                    prefillTarget.filter { it.isDigit() || it == '+' }
                }
            )
            isEnabled = !prefillTarget.contains("@")
            setTextColor(hPalette.textPrimary)
            setHintTextColor(hPalette.textSecondary)
            textSize = 14f
            background = GradientDrawable().apply { setColor(hPalette.cardColor); cornerRadius = dp(hostAct, 10f).toFloat() }
            setPadding(dp(hostAct, 12f), dp(hostAct, 10f), dp(hostAct, 12f), dp(hostAct, 10f))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        targetRow.addView(phoneInput)

        if (!hasPrefilledChat) {
            targetRow.addView(TextView(hostAct).apply {
                text = "Contacts"
                textSize = 12.5f
                setTypeface(Typeface.DEFAULT_BOLD)
                setTextColor(hPalette.accent)
                background = GradientDrawable().apply { setColor(hPalette.cardColor); cornerRadius = dp(hostAct, 10f).toFloat() }
                setPadding(dp(hostAct, 12f), dp(hostAct, 10f), dp(hostAct, 12f), dp(hostAct, 10f))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = dp(hostAct, 8f)
                }
                setOnClickListener {
                    val contacts = mutableListOf<Pair<String, String>>()
                    runCatching {
                        hostAct.contentResolver.query(
                            android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                            arrayOf(
                                android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                                android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER
                            ),
                            null,
                            null,
                            "${android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
                        )?.use { c ->
                            val seen = HashSet<String>()
                            while (c.moveToNext() && contacts.size < 100) {
                                val cname = c.getString(0)?.trim().orEmpty()
                                val cnum = c.getString(1)?.filter { it.isDigit() || it == '+' }.orEmpty()
                                if (cnum.filter { it.isDigit() }.length >= 7 && seen.add(cnum)) {
                                    contacts.add((cname.ifBlank { cnum }) to cnum)
                                }
                            }
                        }
                    }
                    if (contacts.isEmpty()) {
                        Toast.makeText(hostAct, "No contacts found (grant Contacts permission or type number)", Toast.LENGTH_SHORT).show()
                        return@setOnClickListener
                    }
                    val labels = contacts.map { "${it.first} (${it.second})" }.toTypedArray()
                    android.app.AlertDialog.Builder(hostAct)
                        .setTitle("Select contact")
                        .setItems(labels) { _, which ->
                            val picked = contacts[which]
                            resolvedName = picked.first
                            resolvedTarget = picked.second
                            phoneInput.setText(picked.second)
                        }
                        .show()
                }
            })
        }
        dCard.addView(targetRow)

        val msgInput = android.widget.EditText(hostAct).apply {
            hint = "Message to send"
            if (prefillMessage.isNotBlank()) setText(prefillMessage)
            setTextColor(hPalette.textPrimary)
            setHintTextColor(hPalette.textSecondary)
            textSize = 14f
            minLines = 2
            background = GradientDrawable().apply { setColor(hPalette.cardColor); cornerRadius = dp(hostAct, 10f).toFloat() }
            setPadding(dp(hostAct, 12f), dp(hostAct, 10f), dp(hostAct, 12f), dp(hostAct, 10f))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(hostAct, 8f)
            }
        }
        dCard.addView(msgInput)

        val cal = java.util.Calendar.getInstance().apply {
            if (prefillTriggerAtMs != null && prefillTriggerAtMs > System.currentTimeMillis() + 5_000L) {
                timeInMillis = prefillTriggerAtMs
            } else {
                add(java.util.Calendar.MINUTE, 15)
            }
        }
        val previewTxt = TextView(hostAct).apply {
            textSize = 13f
            setTextColor(hPalette.textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(hostAct, 8f) }
        }
        fun updatePreview() {
            val tz = java.util.TimeZone.getDefault().getDisplayName(false, java.util.TimeZone.SHORT)
            val fmt = java.text.SimpleDateFormat("EEE, MMM d • h:mm a", java.util.Locale.getDefault())
            previewTxt.text = "Sends: ${fmt.format(cal.time)} ($tz)"
        }
        updatePreview()

        val dateTimeRow = LinearLayout(hostAct).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(hostAct, 10f), 0, dp(hostAct, 4f))
        }
        val pickDateBtn = TextView(hostAct).apply {
            text = "Pick Date & Time"
            textSize = 13f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(hPalette.accent)
            setPadding(dp(hostAct, 14f), dp(hostAct, 9f), dp(hostAct, 14f), dp(hostAct, 9f))
            background = GradientDrawable().apply { setColor(hPalette.cardColor); cornerRadius = dp(hostAct, 10f).toFloat() }
            setOnClickListener {
                val nowCal = java.util.Calendar.getInstance()
                android.app.DatePickerDialog(
                    hostAct,
                    { _, year, month, dayOfMonth ->
                        cal.set(java.util.Calendar.YEAR, year)
                        cal.set(java.util.Calendar.MONTH, month)
                        cal.set(java.util.Calendar.DAY_OF_MONTH, dayOfMonth)
                        android.app.TimePickerDialog(
                            hostAct,
                            { _, hourOfDay, minute ->
                                cal.set(java.util.Calendar.HOUR_OF_DAY, hourOfDay)
                                cal.set(java.util.Calendar.MINUTE, minute)
                                cal.set(java.util.Calendar.SECOND, 0)
                                updatePreview()
                            },
                            cal.get(java.util.Calendar.HOUR_OF_DAY),
                            cal.get(java.util.Calendar.MINUTE),
                            android.text.format.DateFormat.is24HourFormat(hostAct)
                        ).show()
                    },
                    cal.get(java.util.Calendar.YEAR),
                    cal.get(java.util.Calendar.MONTH),
                    cal.get(java.util.Calendar.DAY_OF_MONTH)
                ).apply {
                    datePicker.minDate = nowCal.timeInMillis
                }.show()
            }
        }
        dateTimeRow.addView(previewTxt)
        dateTimeRow.addView(pickDateBtn)
        dCard.addView(dateTimeRow)

        var dlg: android.app.AlertDialog? = null
        val btnRow = LinearLayout(hostAct).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(hostAct, 12f), 0, 0)
        }
        if (editingId == null) {
            val pendingCount = WhatsAppScheduler.listScheduled(hostAct).size
            btnRow.addView(TextView(hostAct).apply {
                text = if (pendingCount > 0) "Scheduled ($pendingCount)" else "Scheduled"
                textSize = 13f
                setTypeface(Typeface.DEFAULT_BOLD)
                setTextColor(hPalette.accent)
                setPadding(dp(hostAct, 10f), dp(hostAct, 8f), dp(hostAct, 10f), dp(hostAct, 8f))
                background = GradientDrawable().apply { setColor(hPalette.cardColor); cornerRadius = dp(hostAct, 10f).toFloat() }
                setOnClickListener {
                    dlg?.dismiss()
                    showSchedulerManager(hostAct, onDone)
                }
            })
        }
        btnRow.addView(View(hostAct).apply {
            layoutParams = LinearLayout.LayoutParams(0, 1, 1f)
        })
        btnRow.addView(TextView(hostAct).apply {
            text = "Cancel"
            textSize = 14f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(hPalette.textSecondary)
            setPadding(dp(hostAct, 12f), dp(hostAct, 8f), dp(hostAct, 12f), dp(hostAct, 8f))
            setOnClickListener { dlg?.dismiss() }
        })
        btnRow.addView(TextView(hostAct).apply {
            text = if (editingId != null) "Save" else "Schedule"
            textSize = 14f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(if (hPalette.isDark) Color.BLACK else Color.WHITE)
            setPadding(dp(hostAct, 16f), dp(hostAct, 8f), dp(hostAct, 16f), dp(hostAct, 8f))
            background = GradientDrawable().apply { setColor(hPalette.accent); cornerRadius = dp(hostAct, 10f).toFloat() }
            setOnClickListener {
                val target = if (prefillTarget.contains("@")) {
                    prefillTarget
                } else {
                    phoneInput.text?.toString()?.trim().orEmpty().ifBlank { resolvedTarget }
                }
                val msg = msgInput.text?.toString()?.trim().orEmpty()
                val triggerAt = cal.timeInMillis
                val validTarget = target.contains("@") || target.filter { it.isDigit() }.length >= 6
                if (!validTarget || msg.isBlank() || triggerAt <= System.currentTimeMillis() + 5_000L) {
                    Toast.makeText(hostAct, "Enter valid recipient, message, and future time", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                val labelName = if (prefillTarget.contains("@")) resolvedName else resolvedName.ifBlank { target }
                if (editingId != null) {
                    WhatsAppScheduler.cancelScheduled(hostAct, editingId)
                }
                WhatsAppScheduler.scheduleMessage(hostAct, target, labelName, msg, triggerAt)
                Toast.makeText(hostAct, previewTxt.text, Toast.LENGTH_SHORT).show()
                onDone()
                dlg?.dismiss()
            }
        })
        dCard.addView(btnRow)
        dlg = android.app.AlertDialog.Builder(hostAct).setView(dCard).create().apply {
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            show()
            DialogLayoutHelper.applyResponsiveWindowWidth(window, hostAct)
        }
    }

    fun showSchedulerManager(hostAct: Activity, onChanged: () -> Unit = {}) {
        val hPalette = DialogLayoutHelper.appNativePalette(
            context = hostAct,
            bgLight = 0xFFFFFFFF.toInt(),
            bgDark = 0xFF0B141A.toInt(),
            cardLight = 0xFFF2F4F7.toInt(),
            cardDark = 0xFF1F2C34.toInt(),
            headerLight = 0xFF075E54.toInt(),
            headerDark = 0xFF1F2C34.toInt(),
            textPriLight = 0xFF111B21.toInt(),
            textPriDark = 0xFFE9EDEF.toInt(),
            textSecLight = 0xFF667781.toInt(),
            textSecDark = 0xFF8696A0.toInt(),
            accentLight = 0xFF00A884.toInt(),
            accentDark = 0xFF00A884.toInt(),
            dividerLight = 0x1F000000,
            dividerDark = 0x24FFFFFF,
        )
        val dRoot = DialogLayoutHelper.createMaxHeightLinearLayout(hostAct, 0.78f).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(hPalette.bgColor)
                cornerRadius = dp(hostAct, 20f).toFloat()
                setStroke(dp(hostAct, 1f).coerceAtLeast(1), hPalette.dividerColor)
            }
            setPadding(dp(hostAct, 20f), dp(hostAct, 18f), dp(hostAct, 20f), dp(hostAct, 16f))
        }
        dRoot.addView(TextView(hostAct).apply {
            text = "Scheduled Messages"
            textSize = DialogLayoutHelper.resolveThemeTextSizeSp(hostAct, android.R.attr.textAppearanceMedium, 16f)
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(hPalette.textPrimary)
        })
        dRoot.addView(TextView(hostAct).apply {
            text = "View, edit, or delete pending scheduled messages (up to ${WhatsAppScheduler.MAX_SCHEDULE_DAYS} days ahead)."
            textSize = DialogLayoutHelper.resolveThemeTextSizeSp(hostAct, android.R.attr.textAppearanceSmall, 12f)
            setTextColor(hPalette.textSecondary)
            setPadding(0, dp(hostAct, 2f), 0, dp(hostAct, 10f))
        })
        val listScroll = ScrollView(hostAct)
        val listBox = LinearLayout(hostAct).apply { orientation = LinearLayout.VERTICAL }
        listScroll.addView(listBox)
        dRoot.addView(listScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val fmt = java.text.SimpleDateFormat("MMM d, h:mm a", java.util.Locale.getDefault())
        lateinit var renderList: () -> Unit
        renderList = {
            listBox.removeAllViews()
            val items = WhatsAppScheduler.listScheduled(hostAct)
            if (items.isEmpty()) {
                listBox.addView(TextView(hostAct).apply {
                    text = "No scheduled messages yet."
                    textSize = 13f
                    setTextColor(hPalette.textSecondary)
                    setPadding(0, dp(hostAct, 12f), 0, dp(hostAct, 12f))
                })
            } else {
                for (item in items) {
                    val row = LinearLayout(hostAct).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        background = GradientDrawable().apply { setColor(hPalette.cardColor); cornerRadius = dp(hostAct, 12f).toFloat() }
                        setPadding(dp(hostAct, 12f), dp(hostAct, 10f), dp(hostAct, 12f), dp(hostAct, 10f))
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                            topMargin = dp(hostAct, 6f)
                        }
                    }
                    val col = LinearLayout(hostAct).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    }
                    col.addView(TextView(hostAct).apply {
                        text = "${item.displayName} • ${fmt.format(java.util.Date(item.triggerAtMs))}"
                        textSize = 13f
                        setTypeface(Typeface.DEFAULT_BOLD)
                        setTextColor(hPalette.textPrimary)
                    })
                    col.addView(TextView(hostAct).apply {
                        text = item.message
                        textSize = 12f
                        setTextColor(hPalette.textSecondary)
                        maxLines = 2
                    })
                    val editBtn = TextView(hostAct).apply {
                        text = "Edit"
                        textSize = 12f
                        setTypeface(Typeface.DEFAULT_BOLD)
                        setTextColor(hPalette.accent)
                        setPadding(dp(hostAct, 8f), dp(hostAct, 6f), dp(hostAct, 6f), dp(hostAct, 6f))
                        setOnClickListener {
                            showScheduleComposer(
                                hostAct = hostAct,
                                prefillTarget = item.target,
                                prefillName = item.displayName,
                                prefillMessage = item.message,
                                prefillTriggerAtMs = item.triggerAtMs,
                                editingId = item.id,
                            ) {
                                renderList()
                                onChanged()
                            }
                        }
                    }
                    val deleteBtn = TextView(hostAct).apply {
                        text = "Delete"
                        textSize = 12f
                        setTypeface(Typeface.DEFAULT_BOLD)
                        setTextColor(0xFFEF4444.toInt())
                        setPadding(dp(hostAct, 6f), dp(hostAct, 6f), dp(hostAct, 4f), dp(hostAct, 6f))
                        setOnClickListener {
                            WhatsAppScheduler.cancelScheduled(hostAct, item.id)
                            renderList()
                            onChanged()
                        }
                    }
                    row.addView(col)
                    row.addView(editBtn)
                    row.addView(deleteBtn)
                    listBox.addView(row)
                }
            }
        }
        renderList()

        var dlg: android.app.AlertDialog? = null
        val footer = LinearLayout(hostAct).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(hostAct, 12f), 0, 0)
        }
        footer.addView(TextView(hostAct).apply {
            text = "Close"
            textSize = 14f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(hPalette.textSecondary)
            setPadding(dp(hostAct, 12f), dp(hostAct, 8f), dp(hostAct, 12f), dp(hostAct, 8f))
            setOnClickListener { dlg?.dismiss() }
        })
        footer.addView(TextView(hostAct).apply {
            text = "+ Schedule"
            textSize = 14f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(if (hPalette.isDark) Color.BLACK else Color.WHITE)
            setPadding(dp(hostAct, 14f), dp(hostAct, 8f), dp(hostAct, 14f), dp(hostAct, 8f))
            background = GradientDrawable().apply { setColor(hPalette.accent); cornerRadius = dp(hostAct, 10f).toFloat() }
            setOnClickListener {
                showScheduleComposer(hostAct = hostAct) {
                    renderList()
                    onChanged()
                }
            }
        })
        dRoot.addView(footer)
        dlg = android.app.AlertDialog.Builder(hostAct).setView(dRoot).create().apply {
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            show()
            DialogLayoutHelper.applyResponsiveWindowWidth(window, hostAct)
        }
    }

    fun showPdfPreviewDialog(
        hostAct: Activity,
        pdfUri: android.net.Uri,
        externalIntent: android.content.Intent,
    ) {
        val hPalette = DialogLayoutHelper.appNativePalette(
            context = hostAct,
            bgLight = 0xFFFFFFFF.toInt(),
            bgDark = 0xFF0B141A.toInt(),
            cardLight = 0xFFF2F4F7.toInt(),
            cardDark = 0xFF1F2C34.toInt(),
            headerLight = 0xFF075E54.toInt(),
            headerDark = 0xFF1F2C34.toInt(),
            textPriLight = 0xFF111B21.toInt(),
            textPriDark = 0xFFE9EDEF.toInt(),
            textSecLight = 0xFF667781.toInt(),
            textSecDark = 0xFF8696A0.toInt(),
            accentLight = 0xFF00A884.toInt(),
            accentDark = 0xFF00A884.toInt(),
            dividerLight = 0x1F000000,
            dividerDark = 0x24FFFFFF,
        )

        var pfd: android.os.ParcelFileDescriptor? = null
        var renderer: android.graphics.pdf.PdfRenderer? = null
        val opened = runCatching {
            val fd = if (pdfUri.scheme == "file" && !pdfUri.path.isNullOrBlank()) {
                android.os.ParcelFileDescriptor.open(java.io.File(pdfUri.path!!), android.os.ParcelFileDescriptor.MODE_READ_ONLY)
            } else {
                hostAct.contentResolver.openFileDescriptor(pdfUri, "r")
            } ?: return@runCatching false
            pfd = fd
            renderer = android.graphics.pdf.PdfRenderer(fd)
            true
        }.getOrDefault(false)

        if (!opened || renderer == null) {
            runCatching { renderer?.close() }
            runCatching { pfd?.close() }
            WhatsAppUiExtraHooks.bypassPdfPreview.set(true)
            try {
                hostAct.startActivity(externalIntent)
            } finally {
                WhatsAppUiExtraHooks.bypassPdfPreview.set(false)
            }
            return
        }

        val activeRenderer = renderer!!
        val totalPages = activeRenderer.pageCount
        var fileTitle = "PDF Preview"
        runCatching {
            hostAct.contentResolver.query(pdfUri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val name = c.getString(0)?.trim()
                    if (!name.isNullOrBlank()) fileTitle = name
                }
            }
        }

        val dRoot = DialogLayoutHelper.createMaxHeightLinearLayout(hostAct, 0.88f).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(hPalette.bgColor)
                cornerRadius = dp(hostAct, 20f).toFloat()
                setStroke(dp(hostAct, 1f).coerceAtLeast(1), hPalette.dividerColor)
            }
            setPadding(dp(hostAct, 16f), dp(hostAct, 16f), dp(hostAct, 16f), dp(hostAct, 14f))
        }
        dRoot.addView(TextView(hostAct).apply {
            text = fileTitle
            textSize = DialogLayoutHelper.resolveThemeTextSizeSp(hostAct, android.R.attr.textAppearanceMedium, 15.5f)
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(hPalette.textPrimary)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        dRoot.addView(TextView(hostAct).apply {
            text = "$totalPages ${if (totalPages == 1) "page" else "pages"}"
            textSize = 12f
            setTextColor(hPalette.textSecondary)
            setPadding(0, dp(hostAct, 2f), 0, dp(hostAct, 10f))
        })

        val pagesScroll = ScrollView(hostAct)
        val pagesBox = LinearLayout(hostAct).apply {
            orientation = LinearLayout.VERTICAL
        }
        pagesScroll.addView(pagesBox)
        dRoot.addView(pagesScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val targetWidthPx = (hostAct.resources.displayMetrics.widthPixels * 0.82f).toInt().coerceIn(480, 1400)
        var renderedUpTo = 0
        var loadMoreBtn: TextView? = null

        fun renderBatch(count: Int) {
            val end = (renderedUpTo + count).coerceAtMost(totalPages)
            for (idx in renderedUpTo until end) {
                runCatching {
                    activeRenderer.openPage(idx).use { page ->
                        val ratio = targetWidthPx.toFloat() / page.width.coerceAtLeast(1).toFloat()
                        val bmpW = targetWidthPx
                        val bmpH = (page.height * ratio).toInt().coerceAtLeast(1)
                        val bmp = android.graphics.Bitmap.createBitmap(bmpW, bmpH, android.graphics.Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

                        pagesBox.addView(TextView(hostAct).apply {
                            text = "Page ${idx + 1} / $totalPages"
                            textSize = 11.5f
                            setTextColor(hPalette.textSecondary)
                            setPadding(0, if (idx == 0) 0 else dp(hostAct, 10f), 0, dp(hostAct, 4f))
                        })
                        pagesBox.addView(android.widget.ImageView(hostAct).apply {
                            setImageBitmap(bmp)
                            adjustViewBounds = true
                            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
                            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                        })
                    }
                }
            }
            renderedUpTo = end
            loadMoreBtn?.visibility = if (renderedUpTo < totalPages) View.VISIBLE else View.GONE
            loadMoreBtn?.text = "Load more (${totalPages - renderedUpTo} remaining)"
        }

        if (totalPages > 15) {
            loadMoreBtn = TextView(hostAct).apply {
                textSize = 13f
                setTypeface(Typeface.DEFAULT_BOLD)
                setTextColor(hPalette.accent)
                gravity = Gravity.CENTER
                setPadding(dp(hostAct, 12f), dp(hostAct, 10f), dp(hostAct, 12f), dp(hostAct, 10f))
                background = GradientDrawable().apply { setColor(hPalette.cardColor); cornerRadius = dp(hostAct, 10f).toFloat() }
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = dp(hostAct, 10f)
                }
                setOnClickListener {
                    pagesBox.removeView(this)
                    renderBatch(15)
                    if (renderedUpTo < totalPages) pagesBox.addView(this)
                }
            }
        }
        renderBatch(15)
        if (loadMoreBtn != null) {
            pagesBox.addView(loadMoreBtn)
        }

        var dlg: android.app.AlertDialog? = null
        val footer = LinearLayout(hostAct).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(hostAct, 12f), 0, 0)
        }
        footer.addView(TextView(hostAct).apply {
            text = "Open externally"
            textSize = 13.5f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(hPalette.accent)
            setPadding(dp(hostAct, 12f), dp(hostAct, 8f), dp(hostAct, 12f), dp(hostAct, 8f))
            setOnClickListener {
                dlg?.dismiss()
                WhatsAppUiExtraHooks.bypassPdfPreview.set(true)
                try {
                    hostAct.startActivity(externalIntent)
                } finally {
                    WhatsAppUiExtraHooks.bypassPdfPreview.set(false)
                }
            }
        })
        footer.addView(TextView(hostAct).apply {
            text = "Close"
            textSize = 13.5f
            setTypeface(Typeface.DEFAULT_BOLD)
            setTextColor(hPalette.textSecondary)
            setPadding(dp(hostAct, 12f), dp(hostAct, 8f), dp(hostAct, 12f), dp(hostAct, 8f))
            setOnClickListener { dlg?.dismiss() }
        })
        dRoot.addView(footer)

        dlg = android.app.AlertDialog.Builder(hostAct).setView(dRoot).create().apply {
            window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            setOnDismissListener {
                runCatching { activeRenderer.close() }
                runCatching { pfd?.close() }
            }
            show()
            DialogLayoutHelper.applyResponsiveWindowWidth(window, hostAct)
        }
    }

    fun showSettingsDialog(activity: Activity) {
        val ctx = activity
        val sp = WhatsAppPrefs.init(ctx)
        val localizedRes = runCatching {
            val path = bundleApkPath ?: return@runCatching null
            val am = android.content.res.AssetManager::class.java.getDeclaredConstructor().newInstance()
            val addAssetPath = android.content.res.AssetManager::class.java.getMethod("addAssetPath", String::class.java)
            addAssetPath.invoke(am, path)
            @Suppress("DEPRECATION")
            Resources(am, ctx.resources.displayMetrics, ctx.resources.configuration)
        }.getOrNull()
        fun str(id: Int, fallback: String): String =
            runCatching { localizedRes?.getString(id) }.getOrNull() ?: fallback

        val palette = DialogLayoutHelper.appNativePalette(
            context = ctx,
            bgLight = 0xFFFFFFFF.toInt(), bgDark = 0xFF0B141A.toInt(),
            cardLight = 0xFFF0F2F5.toInt(), cardDark = 0xFF1F2C34.toInt(),
            headerLight = 0xFF008069.toInt(), headerDark = 0xFF1F2C34.toInt(),
            textPriLight = 0xFF111B21.toInt(), textPriDark = 0xFFE9EDEF.toInt(),
            textSecLight = 0xFF667781.toInt(), textSecDark = 0xFF8696A0.toInt(),
            accentLight = 0xFF008069.toInt(), accentDark = 0xFF25D366.toInt(),
            dividerLight = 0xFFE0E4E7.toInt(), dividerDark = 0xFF2A3942.toInt(),
        )
        val isDark = palette.isDark
        val bgColor = palette.bgColor
        val cardColor = palette.cardColor
        val textPrimary = palette.textPrimary
        val textSecondary = palette.textSecondary
        val accent = palette.accent
        val dividerColor = palette.dividerColor

        val root = DialogLayoutHelper.createMaxHeightLinearLayout(ctx, 0.80f).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(bgColor)
                cornerRadius = dp(ctx, 24f).toFloat()
            }
            clipToOutline = true
        }

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 20f), dp(ctx, 18f), dp(ctx, 20f), dp(ctx, 14f))
            setBackgroundColor(palette.headerBg)
        }
        header.addView(TextView(ctx).apply {
            text = "NexFusion"
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
        })
        header.addView(TextView(ctx).apply {
            text = str(R.string.wa_settings_subtitle, "WhatsApp Tweaks & Privacy")
            textSize = 12.5f
            setTextColor(0xCCFFFFFF.toInt())
        })
        root.addView(header)

        val searchWrap = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 16f), dp(ctx, 12f), dp(ctx, 16f), dp(ctx, 4f))
        }
        val searchBox = android.widget.EditText(ctx).apply {
            hint = str(R.string.wa_search_hint, "Search toggles…")
            textSize = 14f
            setTextColor(textPrimary)
            setHintTextColor(textSecondary)
            isSingleLine = true
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(ctx, 12f).toFloat()
            }
            setPadding(dp(ctx, 14f), dp(ctx, 10f), dp(ctx, 14f), dp(ctx, 10f))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        searchWrap.addView(io.github.a092devs.nexfusion.extras.shared.SearchClearHelper.wrap(searchBox, textSecondary))
        root.addView(searchWrap)

        val scroll = ScrollView(ctx)
        val list = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 16f), dp(ctx, 6f), dp(ctx, 16f), dp(ctx, 16f))
        }
        list.addView(DialogLayoutHelper.createHintBanner(ctx, palette))
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        data class SectionEntry(val headerView: TextView, val card: LinearLayout, val rows: MutableList<Triple<View, View?, String>> = mutableListOf())
        val sections = mutableListOf<SectionEntry>()
        val cardToSection = mutableMapOf<LinearLayout, SectionEntry>()

        fun addSection(title: String): LinearLayout {
            val headerView = TextView(ctx).apply {
                text = title.uppercase()
                textSize = 11.5f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(accent)
                setPadding(dp(ctx, 6f), dp(ctx, 14f), dp(ctx, 6f), dp(ctx, 6f))
            }
            list.addView(headerView)
            val card = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(cardColor)
                    cornerRadius = dp(ctx, 14f).toFloat()
                }
                setPadding(dp(ctx, 16f), dp(ctx, 6f), dp(ctx, 16f), dp(ctx, 6f))
            }
            list.addView(card)
            val sec = SectionEntry(headerView, card)
            sections += sec
            cardToSection[card] = sec
            return card
        }

        fun showDetailDialog(title: String, detail: String) {
            DialogLayoutHelper.showDetailDialog(
                activity = activity,
                palette = palette,
                typeface = Typeface.DEFAULT,
                title = title,
                detail = detail,
                closeLabel = str(R.string.wa_btn_close, "Got it"),
            )
        }

        fun addRow(
            card: LinearLayout,
            key: String,
            title: String,
            subtitle: String,
            current: Boolean,
            isFirst: Boolean = false,
            details: String? = null,
            subLabel: (() -> String)? = null,
            onSubClick: ((refresh: () -> Unit) -> Unit)? = null,
            onChange: (Boolean) -> Unit,
        ): (() -> Unit)? {
            var divider: View? = null
            if (!isFirst) {
                divider = View(ctx).apply {
                    setBackgroundColor(dividerColor)
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 1f).coerceAtLeast(1))
                }
                card.addView(divider)
            }
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(ctx, 10f), 0, dp(ctx, 10f))
            }
            val textCol = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(ctx, 10f)
                }
            }
            val infoText = details ?: subtitle
            val titleTv = TextView(ctx).apply {
                text = title
                textSize = DialogLayoutHelper.resolveThemeTextSizeSp(ctx, android.R.attr.textAppearanceListItem, 14.5f)
                setTextColor(textPrimary)
            }
            textCol.addView(titleTv)
            textCol.addView(TextView(ctx).apply {
                text = subtitle
                textSize = 12f
                setTextColor(textSecondary)
            })
            var refreshChip: (() -> Unit)? = null
            if (subLabel != null && onSubClick != null) {
                val chip = TextView(ctx).apply {
                    text = subLabel()
                    textSize = 11.5f
                    setTypeface(Typeface.DEFAULT_BOLD)
                    setTextColor(accent)
                    setPadding(dp(ctx, 10f), dp(ctx, 4f), dp(ctx, 10f), dp(ctx, 4f))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(ctx, 999f).toFloat()
                        setColor(Color.argb(28, Color.red(accent), Color.green(accent), Color.blue(accent)))
                        setStroke(dp(ctx, 1f).coerceAtLeast(1), Color.argb(90, Color.red(accent), Color.green(accent), Color.blue(accent)))
                    }
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        topMargin = dp(ctx, 6f)
                    }
                }
                val r = { chip.text = subLabel() }
                refreshChip = r
                chip.setOnClickListener { onSubClick(r) }
                textCol.addView(chip)
            }
            val uiKey = "ui_$key"
            val sw = Switch(ctx).apply {
                isChecked = if (sp.contains(uiKey)) sp.getBoolean(uiKey, current) else current
                thumbTintList = ColorStateList.valueOf(if (isChecked) accent else textSecondary)
                setOnCheckedChangeListener { _, checked ->
                    sp.edit().putBoolean(uiKey, checked).apply()
                    thumbTintList = ColorStateList.valueOf(if (checked) accent else textSecondary)
                    onChange(checked)
                }
            }
            row.addView(textCol)
            row.addView(sw)
            row.setOnClickListener { sw.toggle() }
            row.setOnLongClickListener {
                showDetailDialog(title, infoText)
                true
            }
            card.addView(row)
            cardToSection[card]?.rows?.add(Triple(row, divider, "$title $subtitle $infoText $key".lowercase(Locale.ROOT)))
            return refreshChip
        }

        sections.sortBy { it.headerView.text.toString().lowercase(Locale.ROOT) }
        for (sec in sections) {
            list.removeView(sec.headerView)
            list.removeView(sec.card)
            list.addView(sec.headerView)
            list.addView(sec.card)
            val sortedRows = sec.rows.sortedBy { it.third }
            sec.rows.clear()
            sec.card.removeAllViews()
            sortedRows.forEachIndexed { idx, (row, _, searchable) ->
                val div = if (idx > 0) {
                    View(ctx).apply {
                        setBackgroundColor(dividerColor)
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 1f).coerceAtLeast(1))
                    }.also { sec.card.addView(it) }
                } else null
                sec.card.addView(row)
                sec.rows.add(Triple(row, div, searchable))
            }
        }

        searchBox.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(s: android.text.Editable?) {
                val q = s?.toString()?.trim()?.lowercase(Locale.ROOT) ?: ""
                for (sec in sections) {
                    var visibleCount = 0
                    for ((row, divider, text) in sec.rows) {
                        val match = q.isEmpty() || text.contains(q)
                        row.visibility = if (match) View.VISIBLE else View.GONE
                        divider?.visibility = if (match && visibleCount > 0) View.VISIBLE else View.GONE
                        if (match) visibleCount++
                    }
                    val secVis = if (visibleCount > 0) View.VISIBLE else View.GONE
                    sec.headerView.visibility = secVis
                    sec.card.visibility = secVis
                }
            }
        })

        val themeLauncherCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(ctx, 14f).toFloat()
            }
            setPadding(dp(ctx, 16f), dp(ctx, 14f), dp(ctx, 16f), dp(ctx, 14f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
                topMargin = dp(ctx, 8f)
                bottomMargin = dp(ctx, 4f)
            }
        }
        val themeTextCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        themeTextCol.addView(TextView(ctx).apply {
            text = "Theme"
            textSize = 15f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(textPrimary)
        })
        val themeStatusText = TextView(ctx).apply {
            WhatsAppThemeState.syncFromPrefs(ctx)
            text = if (WhatsAppThemeState.enabled) {
                "On · Colors, chat screen, and navigation bar"
            } else {
                "Off · Tap to customize colors and navigation bar"
            }
            textSize = 12f
            setTextColor(textSecondary)
        }
        themeTextCol.addView(themeStatusText)
        themeLauncherCard.addView(themeTextCol)
        themeLauncherCard.addView(TextView(ctx).apply {
            text = "›"
            textSize = 20f
            setTextColor(accent)
            setPadding(dp(ctx, 8f), 0, 0, 0)
        })
        themeLauncherCard.setOnClickListener {
            WhatsAppThemePicker.showThemeSettingsDialog(activity, isDark, accent) {
                val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    ctx.startActivity(launch)
                }
                android.os.Process.killProcess(android.os.Process.myPid())
                exitProcess(0)
            }
        }
        list.addView(themeLauncherCard)

        fun showOptionSubmenu(
            menuTitle: String,
            menuSubtitle: String,
            options: List<Triple<String, String, String>>,
            selectedValue: String,
            customPlaceholder: String? = null,
            onCustomValidate: ((String) -> String?)? = null,
            onSelect: (String) -> Unit,
        ) {
            val headerSp = DialogLayoutHelper.resolveThemeTextSizeSp(ctx, android.R.attr.textAppearanceMedium, 16f)
            val itemTitleSp = DialogLayoutHelper.resolveThemeTextSizeSp(ctx, android.R.attr.textAppearanceListItem, 14.5f)
            val subSp = DialogLayoutHelper.resolveThemeTextSizeSp(ctx, android.R.attr.textAppearanceSmall, 12f)
            val menuCard = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(ctx, 20f), dp(ctx, 18f), dp(ctx, 20f), dp(ctx, 14f))
                background = GradientDrawable().apply {
                    setColor(bgColor)
                    cornerRadius = dp(ctx, 22f).toFloat()
                    setStroke(dp(ctx, 1f).coerceAtLeast(1), dividerColor)
                }
            }
            menuCard.addView(TextView(ctx).apply {
                text = menuTitle
                textSize = headerSp
                setTypeface(Typeface.DEFAULT_BOLD)
                setTextColor(textPrimary)
            })
            menuCard.addView(TextView(ctx).apply {
                text = menuSubtitle
                textSize = subSp
                setTextColor(textSecondary)
                setPadding(0, dp(ctx, 2f), 0, dp(ctx, 10f))
            })
            var menuDlg: android.app.AlertDialog? = null
            val presetValues = options.map { it.first }.toSet()
            options.forEachIndexed { idx, (value, label, desc) ->
                if (idx > 0) {
                    menuCard.addView(View(ctx).apply {
                        setBackgroundColor(dividerColor)
                        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 1f).coerceAtLeast(1))
                    })
                }
                val selected = selectedValue == value
                val optRow = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(ctx, 11f), 0, dp(ctx, 11f))
                }
                val rb = android.widget.RadioButton(ctx).apply {
                    isChecked = selected
                    isClickable = false
                    isFocusable = false
                    buttonTintList = ColorStateList.valueOf(if (selected) accent else textSecondary)
                }
                val col = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginStart = dp(ctx, 8f)
                    }
                }
                col.addView(TextView(ctx).apply {
                    text = label
                    textSize = itemTitleSp
                    setTypeface(Typeface.DEFAULT, if (selected) Typeface.BOLD else Typeface.NORMAL)
                    setTextColor(if (selected) accent else textPrimary)
                })
                col.addView(TextView(ctx).apply {
                    text = desc
                    textSize = subSp
                    setTextColor(textSecondary)
                })
                optRow.addView(rb)
                optRow.addView(col)
                optRow.setOnClickListener {
                    onSelect(value)
                    menuDlg?.dismiss()
                }
                menuCard.addView(optRow)
            }
            if (customPlaceholder != null && onCustomValidate != null) {
                menuCard.addView(View(ctx).apply {
                    setBackgroundColor(dividerColor)
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 1f).coerceAtLeast(1))
                })
                val isCustomActive = !presetValues.contains(selectedValue)
                val customRow = LinearLayout(ctx).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dp(ctx, 10f), 0, dp(ctx, 4f))
                }
                val customInput = android.widget.EditText(ctx).apply {
                    hint = customPlaceholder
                    if (isCustomActive) setText(selectedValue)
                    inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL
                    textSize = itemTitleSp
                    setTextColor(textPrimary)
                    setHintTextColor(textSecondary)
                    isSingleLine = true
                    background = GradientDrawable().apply {
                        setColor(cardColor)
                        cornerRadius = dp(ctx, 10f).toFloat()
                    }
                    setPadding(dp(ctx, 12f), dp(ctx, 8f), dp(ctx, 12f), dp(ctx, 8f))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        marginEnd = dp(ctx, 8f)
                    }
                }
                val applyBtn = TextView(ctx).apply {
                    text = "Apply"
                    textSize = subSp
                    setTypeface(Typeface.DEFAULT_BOLD)
                    setTextColor(if (isDark) Color.BLACK else Color.WHITE)
                    setPadding(dp(ctx, 14f), dp(ctx, 9f), dp(ctx, 14f), dp(ctx, 9f))
                    background = GradientDrawable().apply {
                        setColor(accent)
                        cornerRadius = dp(ctx, 10f).toFloat()
                    }
                    setOnClickListener {
                        val parsed = onCustomValidate(customInput.text?.toString().orEmpty().trim())
                        if (parsed != null) {
                            onSelect(parsed)
                            menuDlg?.dismiss()
                        } else {
                            Toast.makeText(ctx, "Enter a valid value ($customPlaceholder)", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
                customRow.addView(customInput)
                customRow.addView(applyBtn)
                menuCard.addView(customRow)
            }
            val footer = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(0, dp(ctx, 8f), 0, 0)
            }
            footer.addView(TextView(ctx).apply {
                text = "Cancel"
                textSize = itemTitleSp
                setTypeface(Typeface.DEFAULT_BOLD)
                setTextColor(accent)
                setPadding(dp(ctx, 12f), dp(ctx, 6f), dp(ctx, 8f), dp(ctx, 6f))
                setOnClickListener { menuDlg?.dismiss() }
            })
            menuCard.addView(footer)
            menuDlg = android.app.AlertDialog.Builder(activity).setView(menuCard).create().apply {
                window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                show()
                DialogLayoutHelper.applyResponsiveWindowWidth(window, ctx)
            }
        }

        val uiCard = addSection("Theme & Appearance")
        var refreshDpiChip: (() -> Unit)? = null
        refreshDpiChip = addRow(
            uiCard,
            "custom_dpi_time",
            "Compact DPI scaling",
            "Apply compact font scaling inside WhatsApp",
            WhatsAppExtraUiFlags.customDpiTime,
            isFirst = true,
            details = "Lowers WhatsApp's font scale when opening activities so more chats and messages fit on screen. Restart WhatsApp after toggling.",
            subLabel = { "Scale: ${WhatsAppExtraUiFlags.customDpiScale}x \u25BE" },
            onSubClick = {
                showOptionSubmenu(
                    menuTitle = "Compact font scale",
                    menuSubtitle = "Choose a preset or enter a custom scale (0.70–1.00)",
                    options = listOf(
                        Triple("0.85", "0.85x", "Extra compact text across chats and lists"),
                        Triple("0.90", "0.90x", "Compact text for fitting more content"),
                        Triple("0.92", "0.92x (Default)", "Balanced compact font scale"),
                        Triple("0.95", "0.95x", "Subtle reduction from system font size"),
                    ),
                    selectedValue = WhatsAppExtraUiFlags.customDpiScale,
                    customPlaceholder = "Custom (0.70 - 1.00)",
                    onCustomValidate = { raw ->
                        val f = raw.toFloatOrNull()
                        if (f != null && f in 0.70f..1.00f) String.format(Locale.US, "%.2f", f) else null
                    },
                ) { value ->
                    WhatsAppExtraUiFlags.customDpiScale = value
                    WhatsAppPrefs.putString(ctx, "custom_dpi_scale", value)
                    refreshDpiChip?.invoke()
                }
            },
        ) {
            WhatsAppExtraUiFlags.customDpiTime = it
        }
        addRow(uiCard, "hide_home_tabs", "Hide extra home tabs", "Hide Communities and Calls bottom tabs", WhatsAppExtraUiFlags.hideHomeTabs, details = "Hides the Communities and Calls tabs from WhatsApp's bottom navigation bar for a cleaner Chats/Updates layout. Restart WhatsApp to apply cleanly.") {
            WhatsAppExtraUiFlags.hideHomeTabs = it
        }
        addRow(uiCard, "hide_meta_ai", "Hide Meta AI", "Hide Meta AI floating button and prompts", WhatsAppExtraUiFlags.hideMetaAi, details = "Hides the Meta AI floating action button and Meta AI entry points inside the app.") {
            WhatsAppExtraUiFlags.hideMetaAi = it
        }

        val privacyCard = addSection(str(R.string.wa_section_privacy, "Privacy"))
        addRow(privacyCard, "always_online", "Always online", "Keep presence online in background", WhatsAppExtraPrivacyFlags.alwaysOnline, isFirst = true, details = "Blocks WhatsApp from transitioning your presence state to unavailable when you leave the app. Note: WhatsApp must stay alive in your recent apps / background (not force-stopped) for your account to remain online.") {
            WhatsAppExtraPrivacyFlags.alwaysOnline = it
        }
        addRow(privacyCard, "anti_disappearing", str(R.string.wa_title_anti_disappearing, "Anti-disappearing messages"), str(R.string.wa_desc_anti_disappearing, "Prevent disappearing messages from expiring"), WhatsAppFeatureFlags.antiDisappearing, details = "Prevents incoming disappearing messages from being purged when their timer expires.") {
            WhatsAppFeatureFlags.antiDisappearing = it
        }
        addRow(privacyCard, "block_calls", str(R.string.wa_title_block_calls, "Block incoming calls"), str(R.string.wa_desc_block_calls, "Block incoming WhatsApp voice & video calls"), WhatsAppFeatureFlags.blockCalls, details = "Automatically rejects incoming WhatsApp voice and video calls.") {
            WhatsAppFeatureFlags.blockCalls = it
        }
        addRow(privacyCard, "blue_on_reply", str(R.string.wa_title_blue_on_reply, "Blue ticks on reply"), str(R.string.wa_desc_blue_on_reply, "Keep read receipts hidden until you send a reply"), WhatsAppPrivacyState.blueOnReply, details = "Holds outgoing read receipts when you open a chat and flushes them as soon as you send a reply or reaction. Requires 'Hide read receipts' and 'Ghost mode' to be OFF.") {
            WhatsAppPrivacyState.blueOnReply = it
        }
        addRow(privacyCard, "screenshot_bypass", "Bypass screenshot restriction", "Allow screenshots in view-once, profiles, and locked chats", WhatsAppExtraPrivacyFlags.screenshotBypass, details = "Clears FLAG_SECURE on WhatsApp windows and surfaces so screenshots and screen recordings work in view-once media, profile photos, and locked chats.") {
            WhatsAppExtraPrivacyFlags.screenshotBypass = it
        }
        addRow(privacyCard, "disable_view_once", str(R.string.wa_title_disable_view_once, "Disable view once"), str(R.string.wa_desc_disable_view_once, "Open view-once media multiple times"), WhatsAppFeatureFlags.disableViewOnce, details = "Prevents view-once photos and videos from being marked as expired after you open them, allowing unlimited replays.") {
            WhatsAppFeatureFlags.disableViewOnce = it
        }
        addRow(privacyCard, "dnd_mode", "DND mode", "Block WhatsApp traffic without turning off device internet", WhatsAppExtraPrivacyFlags.dndMode, details = "Pauses WhatsApp's message handler inside the app so messages are not sent or received while your device stays online. Restart WhatsApp if an active connection is already open.") {
            WhatsAppExtraPrivacyFlags.dndMode = it
        }
        addRow(privacyCard, "freeze_last_seen", str(R.string.wa_title_freeze_last_seen, "Freeze last seen"), str(R.string.wa_desc_freeze_last_seen, "Stops presence updates (may make chat last seen stale)"), WhatsAppPrivacyState.freezeLastSeen, details = "Blocks outgoing last-seen updates so your timestamp stays frozen. Note: WhatsApp may also stop showing live last-seen updates for others while active.") {
            WhatsAppPrivacyState.freezeLastSeen = it
        }
        addRow(privacyCard, "ghost_mode", str(R.string.wa_title_ghost_mode, "Ghost mode"), str(R.string.wa_desc_ghost_mode, "Hide typing, read ticks, status views & delivery ticks"), WhatsAppPrivacyState.ghostMode, details = "Master stealth switch: suppresses outgoing read ticks, played receipts, delivery ticks, typing/recording indicators, and status view receipts all at once.") {
            WhatsAppPrivacyState.ghostMode = it
        }
        addRow(privacyCard, "hide_archived", "Hide archived chats", "Hide the Archived row from the chat list", WhatsAppExtraPrivacyFlags.hideArchived, details = "Collapses the Archived chats banner row from the top/bottom of your main chat list.") {
            WhatsAppExtraPrivacyFlags.hideArchived = it
        }
        addRow(privacyCard, "hide_delivered", str(R.string.wa_title_hide_delivered, "Hide delivered ticks"), str(R.string.wa_desc_hide_delivered, "Suppress outgoing delivery receipts"), WhatsAppPrivacyState.hideDelivered, details = "Drops outgoing delivery receipt stanzas so senders see a single tick until you reply or disable this option.") {
            WhatsAppPrivacyState.hideDelivered = it
        }
        addRow(privacyCard, "locked_chats_privacy", "Hide locked chats entry", "Hide Locked Chats entry point from chat list", WhatsAppExtraPrivacyFlags.lockedChatsPrivacy, details = "Hides the Locked Chats entry row from the chat list so it isn't visible at a glance.") {
            WhatsAppExtraPrivacyFlags.lockedChatsPrivacy = it
        }
        addRow(privacyCard, "hide_played", str(R.string.wa_title_hide_played, "Hide played receipts"), str(R.string.wa_desc_hide_played, "Listen to voice notes without sending played ticks"), WhatsAppFeatureFlags.hidePlayed, details = "Prevents sending blue microphone played receipts when you listen to incoming voice notes.") {
            WhatsAppFeatureFlags.hidePlayed = it
        }
        addRow(privacyCard, "hide_read", str(R.string.wa_title_hide_read, "Hide read receipts"), str(R.string.wa_desc_hide_read, "Read messages without sending blue ticks"), WhatsAppPrivacyState.hideRead, details = "Blocks all outgoing read receipts for chats while still letting you see others' blue ticks. Overrides 'Blue ticks on reply' when enabled.") {
            WhatsAppPrivacyState.hideRead = it
        }
        addRow(privacyCard, "hide_status_view", str(R.string.wa_title_hide_status_view, "Hide status view"), str(R.string.wa_desc_hide_status_view, "Watch statuses silently"), WhatsAppPrivacyState.hideStatusView, details = "Prevents your name from appearing in the viewer list when watching contacts' statuses.") {
            WhatsAppPrivacyState.hideStatusView = it
        }
        addRow(privacyCard, "hide_typing", str(R.string.wa_title_hide_typing, "Hide typing & recording"), str(R.string.wa_desc_hide_typing, "Hide composing and voice recording status"), WhatsAppPrivacyState.hideTyping, details = "Stops WhatsApp from sending 'typing...' and 'recording audio...' presence indicators.") {
            WhatsAppPrivacyState.hideTyping = it
        }
        addRow(privacyCard, "presence_indicators", "Presence alerts", "Show subtle toast when a contact becomes active", WhatsAppExtraPrivacyFlags.presenceIndicators, details = "Shows a brief toast notification (rate-limited to once every 15s) when presence packets arrive from a contact.") {
            WhatsAppExtraPrivacyFlags.presenceIndicators = it
        }

        val generalCard = addSection("Chats & Messaging")
        val antiRevokeChipRefreshers = mutableListOf<() -> Unit>()
        fun styleChipText(): String =
            if (WhatsAppFeatureFlags.antiRevokeStyle == "icon") "Indicator: Icon \u25BE" else "Indicator: Text \u25BE"
        fun showAntiRevokeStyleMenu() {
            showOptionSubmenu(
                menuTitle = "Deleted indicator style",
                menuSubtitle = "Choose how revoked messages and statuses are marked",
                options = listOf(
                    Triple("text", "Text", "Shows 'Deleted' next to the timestamp and in status headers"),
                    Triple("icon", "Icon", "Shows a trash can icon instead of text"),
                ),
                selectedValue = WhatsAppFeatureFlags.antiRevokeStyle,
            ) { value ->
                WhatsAppFeatureFlags.antiRevokeStyle = value
                WhatsAppPrefs.putString(ctx, "anti_revoke_style", value)
                antiRevokeChipRefreshers.forEach { it() }
            }
        }
        addRow(generalCard, "anti_ban_spoofer", str(R.string.wa_title_anti_ban_spoofer, "Anti-ban & bootloader spoofer"), str(R.string.wa_desc_anti_ban_spoofer, "Hide root, ADB, emulator & unlocked bootloader"), WhatsAppFeatureFlags.antiBanSpoofer, isFirst = true, details = "Spoofs system properties and bootloader/root checks inside WhatsApp's process to reduce modified-client detection risk.") {
            WhatsAppFeatureFlags.antiBanSpoofer = it
        }
        addRow(
            generalCard,
            "anti_revoke",
            str(R.string.wa_title_anti_revoke, "Anti-revoke messages"),
            str(R.string.wa_desc_anti_revoke, "Prevent senders from deleting messages"),
            WhatsAppFeatureFlags.antiRevoke,
            details = "Intercepts 'Delete for everyone' revoke events so deleted messages remain readable in your chat.",
            subLabel = { styleChipText() },
            onSubClick = { showAntiRevokeStyleMenu() },
        ) {
            WhatsAppFeatureFlags.antiRevoke = it
        }?.let { antiRevokeChipRefreshers.add(it) }
        addRow(
            generalCard,
            "anti_revoke_status",
            str(R.string.wa_title_anti_revoke_status, "Anti-revoke statuses"),
            str(R.string.wa_desc_anti_revoke_status, "Prevent senders from deleting statuses"),
            WhatsAppFeatureFlags.antiRevokeStatus,
            details = "Keeps statuses visible even after the uploader deletes them.",
            subLabel = { styleChipText() },
            onSubClick = { showAntiRevokeStyleMenu() },
        ) {
            WhatsAppFeatureFlags.antiRevokeStatus = it
        }?.let { antiRevokeChipRefreshers.add(it) }
        addRow(generalCard, "ab_props_override", "Beta AB props unlock", "Enable experimental WhatsApp feature flags", WhatsAppExtraChatFlags.abPropsOverride, details = "Overrides selected internal ABPropsManager boolean flags (experimental server-gated flags). Note: Available flags depend on your WhatsApp build; restart after toggling.") {
            WhatsAppExtraChatFlags.abPropsOverride = it
        }
        addRow(generalCard, "delete_anytime", str(R.string.wa_title_delete_anytime, "Delete for everyone anytime"), str(R.string.wa_desc_delete_anytime, "Remove the time limit for deleting messages"), WhatsAppFeatureFlags.deleteAnytime, details = "Removes WhatsApp's client-side time limit check on 'Delete for everyone' (server enforcement may still apply on very old messages).") {
            WhatsAppFeatureFlags.deleteAnytime = it
        }
        addRow(generalCard, "show_edit_history", str(R.string.wa_title_show_edit_history, "Edit history"), str(R.string.wa_desc_show_edit_history, "View previous versions of edited messages"), WhatsAppFeatureFlags.showEditHistory, details = "Records previous text whenever someone edits a message so you can inspect the edit history.") {
            WhatsAppFeatureFlags.showEditHistory = it
        }
        var refreshCopyChip: (() -> Unit)? = null
        fun copySenderChipText(): String =
            if (WhatsAppFeatureFlags.stripCopySenderName) "Sender name: Remove \u25BE" else "Sender name: Keep \u25BE"
        fun showCopySenderMenu() {
            showOptionSubmenu(
                menuTitle = "Copy sender name",
                menuSubtitle = "Choose whether to keep or remove sender names when copying multiple messages",
                options = listOf(
                    Triple("keep", "Keep", "Keep Contact Name: before each message"),
                    Triple("remove", "Remove", "Strip Contact Name: and copy only message text"),
                ),
                selectedValue = if (WhatsAppFeatureFlags.stripCopySenderName) "remove" else "keep",
            ) { value ->
                val remove = (value == "remove")
                WhatsAppFeatureFlags.stripCopySenderName = remove
                WhatsAppPrefs.putString(ctx, "strip_copy_sender_name", value)
                refreshCopyChip?.invoke()
            }
        }
        refreshCopyChip = addRow(
            generalCard,
            "strip_copy_timestamps",
            "Copy without date & time",
            "Remove date and time prefixes when copying multiple messages",
            WhatsAppFeatureFlags.stripCopyTimestamps,
            details = "Strips WhatsApp's [date, time] prefixes when you select multiple messages and tap Copy. Use the submenu pill to also remove sender names.",
            subLabel = { copySenderChipText() },
            onSubClick = { showCopySenderMenu() },
        ) {
            WhatsAppFeatureFlags.stripCopyTimestamps = it
        }
        addRow(generalCard, "no_show_more", str(R.string.wa_title_no_show_more, "Expand long messages"), str(R.string.wa_desc_no_show_more, "Automatically expand truncated Read more messages"), WhatsAppFeatureFlags.noShowMore, details = "Shows the full text of long messages immediately without requiring you to tap 'Read more'.") {
            WhatsAppFeatureFlags.noShowMore = it
        }
        addRow(generalCard, "hide_channels", str(R.string.wa_title_hide_channels, "Hide channels"), str(R.string.wa_desc_hide_channels, "Hide channel recommendations and sections in Updates"), WhatsAppFeatureFlags.hideChannels, details = "Hides suggested channels and channel sections from the Updates tab.") {
            WhatsAppFeatureFlags.hideChannels = it
        }
        addRow(generalCard, "hide_forward_tag", str(R.string.wa_title_hide_forward_tag, "Hide forward tag"), str(R.string.wa_desc_hide_forward_tag, "Hide forwarded label when forwarding messages"), WhatsAppFeatureFlags.hideForwardTag, details = "Strips the 'Forwarded' / 'Forwarded many times' label when you forward messages.") {
            WhatsAppFeatureFlags.hideForwardTag = it
        }
        addRow(generalCard, "hide_status_ads", "Hide status ads", "Hide sponsored ads in Status & Updates", WhatsAppFeatureFlags.hideStatusAds, details = "Blocks WhatsApp status ad verification (WAMO), disables ad AB flags, and hides sponsored ad cards in Updates.") {
            WhatsAppFeatureFlags.hideStatusAds = it
        }
        addRow(generalCard, "jump_first_message", "Jump to first message", "Add menu option to scroll to the first message in a chat", WhatsAppExtraChatFlags.jumpFirstMessage, details = "Adds 'Jump to first message' inside a chat's ⋮ overflow menu to scroll to the top of the loaded chat list.") {
            WhatsAppExtraChatFlags.jumpFirstMessage = it
        }
        addRow(generalCard, "status_no_auto_skip", str(R.string.wa_title_status_no_auto_skip, "Keep status on screen"), str(R.string.wa_desc_status_no_auto_skip, "Keep status on screen until you tap or swipe"), WhatsAppFeatureFlags.statusNoAutoSkip, details = "Stops statuses from automatically advancing when the timer bar finishes.") {
            WhatsAppFeatureFlags.statusNoAutoSkip = it
        }
        addRow(generalCard, "preserve_delete_for_me", "Preserve deleted messages vault", "Back up messages locally on Delete for me", WhatsAppExtraChatFlags.preserveDeleteForMe, details = "Saves a local backup entry in nexfusion_wa_deleted_vault preferences whenever 'Delete for me' is invoked.") {
            WhatsAppExtraChatFlags.preserveDeleteForMe = it
        }
        addRow(generalCard, "remove_forward_limit", str(R.string.wa_title_remove_forward_limit, "Remove forward limit"), str(R.string.wa_desc_remove_forward_limit, "Forward messages to more chats at once"), WhatsAppFeatureFlags.removeForwardLimit, details = "Removes the 5-chat selection cap when forwarding messages.") {
            WhatsAppFeatureFlags.removeForwardLimit = it
        }
        addRow(generalCard, "show_last_seen_online", str(R.string.wa_title_show_last_seen_online, "Show last seen & online"), str(R.string.wa_desc_show_last_seen_online, "Display last seen and online status on chat list"), WhatsAppFeatureFlags.showLastSeenOnline, details = "Displays contacts' last seen / online status directly on the main chat list.") {
            WhatsAppFeatureFlags.showLastSeenOnline = it
        }
        addRow(generalCard, "spoof_play_store", str(R.string.wa_title_spoof_play_store, "Spoof Play Store installer"), str(R.string.wa_desc_spoof_play_store, "Report Google Play Store as installer source. Use at your own risk — may lead to ban"), WhatsAppFeatureFlags.spoofPlayStore, details = "Reports com.android.vending as the package installer source to WhatsApp. Use at your own risk.") {
            WhatsAppFeatureFlags.spoofPlayStore = it
        }
        addRow(generalCard, "sticker_confirm", "Sticker confirmation", "Confirm before sending stickers", WhatsAppExtraChatFlags.stickerConfirm, details = "Shows a 'Send Sticker?' confirmation prompt whenever you tap a sticker in the picker.") {
            WhatsAppExtraChatFlags.stickerConfirm = it
        }
        addRow(generalCard, "translate_messages", str(R.string.wa_title_translate_messages, "Translate chat & messages"), str(R.string.wa_desc_translate_messages, "Translate chats and selected messages"), WhatsAppFeatureFlags.translateMessages, details = "Adds translation support for chats and selected messages.") {
            WhatsAppFeatureFlags.translateMessages = it
        }
        addRow(generalCard, "unlimited_pinned_chats", str(R.string.wa_title_unlimited_pinned_chats, "Unlimited pinned chats"), str(R.string.wa_desc_unlimited_pinned_chats, "Pin more than 3 chats in the chat list"), WhatsAppFeatureFlags.unlimitedPinnedChats, details = "Lifts the 3-chat limit on pinned conversations in your chat list.") {
            WhatsAppFeatureFlags.unlimitedPinnedChats = it
        }
        addRow(generalCard, "voice_note_transcript", "Voice note transcription", "Enable voice note transcription feature flags", WhatsAppExtraChatFlags.voiceNoteTranscript, details = "Enables WhatsApp's built-in voice note transcription AB props (requires language model download inside WhatsApp Settings → Chats → Voice message transcripts).") {
            WhatsAppExtraChatFlags.voiceNoteTranscript = it
        }

        val mediaCard = addSection(str(R.string.wa_section_media, "Media & Downloads"))
        addRow(mediaCard, "audio_to_sticker", str(R.string.wa_title_audio_to_sticker, "Add audio to sticker"), str(R.string.wa_desc_audio_to_sticker, "Enable WhatsApp hidden audio sticker creation & playback"), WhatsAppFeatureFlags.audioToSticker, isFirst = true, details = "Enables WhatsApp's hidden audio sticker creation and playback flags. Restart WhatsApp after toggling.") {
            WhatsAppFeatureFlags.audioToSticker = it
            syncAudioToStickerProps(null)
        }
        addRow(mediaCard, "batch_export_media", "Batch export chat media", "Export WhatsApp media to Downloads/NexFusion/WhatsAppExport", WhatsAppExtraUiFlags.batchExportMedia, details = "Adds 'Export WA media' in the Home ⋮ menu to copy WhatsApp media files into /sdcard/Download/NexFusion/WhatsAppExport/.") {
            WhatsAppExtraUiFlags.batchExportMedia = it
        }
        addRow(mediaCard, "disable_proximity", "Disable proximity sensor", "Prevent screen turning off during voice notes", WhatsAppExtraChatFlags.disableProximity, details = "Suppresses proximity sensor 'near' events inside WhatsApp so the screen won't black out when playing voice notes.") {
            WhatsAppExtraChatFlags.disableProximity = it
        }
        addRow(mediaCard, "download_profile", str(R.string.wa_title_download_profile, "Download profile photo"), str(R.string.wa_desc_download_profile, "Save contact and group avatars"), WhatsAppFeatureFlags.downloadProfile, details = "Adds a download option when viewing contact or group profile photos.") {
            WhatsAppFeatureFlags.downloadProfile = it
        }
        addRow(mediaCard, "download_status", str(R.string.wa_title_download_status, "Download status"), str(R.string.wa_desc_download_status, "Save photo and video statuses"), WhatsAppFeatureFlags.downloadStatus, details = "Adds a download button in the status viewer to save photo and video statuses.") {
            WhatsAppFeatureFlags.downloadStatus = it
        }
        addRow(mediaCard, "download_view_once", str(R.string.wa_title_download_view_once, "Download view once"), str(R.string.wa_desc_download_view_once, "Save view-once photos and videos"), WhatsAppFeatureFlags.downloadViewOnce, details = "Adds a download button in the view-once viewer to save view-once media locally.") {
            WhatsAppFeatureFlags.downloadViewOnce = it
        }
        addRow(mediaCard, "hd_media_quality", str(R.string.wa_title_hd_media_quality, "HD media quality"), str(R.string.wa_desc_hd_media_quality, "Send photos and videos in higher quality"), WhatsAppFeatureFlags.hdMediaQuality, details = "Increases default resolution and quality limits when sending photos and videos.") {
            WhatsAppFeatureFlags.hdMediaQuality = it
        }
        addRow(mediaCard, "media_preview", str(R.string.wa_title_media_preview, "Media preview"), str(R.string.wa_desc_media_preview, "Preview un-downloaded media beside the chat bubble"), WhatsAppFeatureFlags.mediaPreview, details = "Shows a preview option beside un-downloaded media bubbles.") {
            WhatsAppFeatureFlags.mediaPreview = it
        }
        addRow(mediaCard, "parallel_downloads", "Parallel media downloads", "Increase concurrent media download threads", WhatsAppExtraChatFlags.parallelDownloads, details = "Increases small media download ThreadPoolExecutor core pool sizes (1–2 -> 6) so multiple media items download simultaneously.") {
            WhatsAppExtraChatFlags.parallelDownloads = it
        }

        val statusCallsCard = addSection("Status & Calls")
        addRow(statusCallsCard, "call_privacy_advanced", "Advanced call privacy", "Use silent/no-internet call rejection mode", WhatsAppExtraStatusCallsFlags.callPrivacyAdvanced, isFirst = true, details = "Uses silent reject code 0 when rejecting calls via Voip.rejectCall.") {
            WhatsAppExtraStatusCallsFlags.callPrivacyAdvanced = it
        }
        addRow(statusCallsCard, "call_recording", "Call recording", "Record WhatsApp calls to Downloads/NexFusion/CallRecordings", WhatsAppExtraStatusCallsFlags.callRecording, details = "Automatically starts a VOICE_COMMUNICATION MediaRecorder when VoipActivity starts and saves .m4a recordings to /sdcard/Download/NexFusion/CallRecordings/.") {
            WhatsAppExtraStatusCallsFlags.callRecording = it
        }
        addRow(statusCallsCard, "copy_status_text", "Copy status text", "Long-press status text or captions to copy", WhatsAppExtraStatusCallsFlags.copyStatusText, details = "Long-press any text status or media status caption to copy its text to the clipboard.") {
            WhatsAppExtraStatusCallsFlags.copyStatusText = it
        }
        addRow(statusCallsCard, "text_status_composer", "Extended text status", "Remove character length limits in text status composer", WhatsAppExtraStatusCallsFlags.textStatusComposer, details = "Clears InputFilter length restrictions on the TextStatusComposerActivity input box.") {
            WhatsAppExtraStatusCallsFlags.textStatusComposer = it
        }

        fun showAutoReplyConfigDialog(onSaved: () -> Unit) {
            val dCard = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(ctx, 20f), dp(ctx, 18f), dp(ctx, 20f), dp(ctx, 16f))
                background = GradientDrawable().apply {
                    setColor(bgColor)
                    cornerRadius = dp(ctx, 20f).toFloat()
                    setStroke(dp(ctx, 1f).coerceAtLeast(1), dividerColor)
                }
            }
            dCard.addView(TextView(ctx).apply {
                text = "Auto-Reply Configuration"
                textSize = DialogLayoutHelper.resolveThemeTextSizeSp(ctx, android.R.attr.textAppearanceMedium, 16f)
                setTypeface(Typeface.DEFAULT_BOLD)
                setTextColor(textPrimary)
            })
            dCard.addView(TextView(ctx).apply {
                text = "Automatically replies via notification quick-reply when incoming messages match."
                textSize = DialogLayoutHelper.resolveThemeTextSizeSp(ctx, android.R.attr.textAppearanceSmall, 12f)
                setTextColor(textSecondary)
                setPadding(0, dp(ctx, 2f), 0, dp(ctx, 12f))
            })
            var selectedMode = WhatsAppExtraUiFlags.autoReplyMode
            val modeBtns = mutableMapOf<String, TextView>()
            val modeRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 0, 0, dp(ctx, 10f))
            }
            listOf("exact" to "Exact", "contains" to "Contains", "all" to "All msgs").forEachIndexed { i, (mKey, mLabel) ->
                val chip = TextView(ctx).apply {
                    text = mLabel
                    textSize = 12f
                    setTypeface(Typeface.DEFAULT_BOLD)
                    gravity = Gravity.CENTER
                    setPadding(dp(ctx, 10f), dp(ctx, 7f), dp(ctx, 10f), dp(ctx, 7f))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (i > 0) marginStart = dp(ctx, 6f)
                    }
                }
                modeBtns[mKey] = chip
                modeRow.addView(chip)
            }
            fun refreshModes() {
                modeBtns.forEach { (k, v) ->
                    val active = k == selectedMode
                    v.setTextColor(if (active) (if (isDark) Color.BLACK else Color.WHITE) else textPrimary)
                    v.background = GradientDrawable().apply {
                        cornerRadius = dp(ctx, 10f).toFloat()
                        setColor(if (active) accent else cardColor)
                    }
                }
            }
            modeBtns.forEach { (k, v) -> v.setOnClickListener { selectedMode = k; refreshModes() } }
            refreshModes()
            dCard.addView(modeRow)

            fun makeField(label: String, initial: String, hintText: String, numeric: Boolean = false): android.widget.EditText {
                dCard.addView(TextView(ctx).apply {
                    text = label
                    textSize = 12f
                    setTextColor(textSecondary)
                    setPadding(0, dp(ctx, 4f), 0, dp(ctx, 4f))
                })
                return android.widget.EditText(ctx).apply {
                    setText(initial)
                    hint = hintText
                    if (numeric) inputType = android.text.InputType.TYPE_CLASS_NUMBER
                    setTextColor(textPrimary)
                    setHintTextColor(textSecondary)
                    textSize = 14f
                    background = GradientDrawable().apply { setColor(cardColor); cornerRadius = dp(ctx, 10f).toFloat() }
                    setPadding(dp(ctx, 12f), dp(ctx, 10f), dp(ctx, 12f), dp(ctx, 10f))
                }.also { dCard.addView(it) }
            }
            val kwInput = makeField("Trigger keyword (ignored in 'All msgs' mode)", WhatsAppExtraUiFlags.autoReplyKeyword, "e.g. ping")
            val replyInput = makeField("Reply message", WhatsAppExtraUiFlags.autoReplyText, "Enter auto-reply text")
            val cdInput = makeField("Cooldown per contact (seconds)", WhatsAppExtraUiFlags.autoReplyCooldownSec.toString(), "120", numeric = true)

            var dlg: android.app.AlertDialog? = null
            val btnRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.END
                setPadding(0, dp(ctx, 14f), 0, 0)
            }
            btnRow.addView(TextView(ctx).apply {
                text = "Cancel"
                textSize = 14f
                setTypeface(Typeface.DEFAULT_BOLD)
                setTextColor(textSecondary)
                setPadding(dp(ctx, 12f), dp(ctx, 8f), dp(ctx, 12f), dp(ctx, 8f))
                setOnClickListener { dlg?.dismiss() }
            })
            btnRow.addView(TextView(ctx).apply {
                text = "Save"
                textSize = 14f
                setTypeface(Typeface.DEFAULT_BOLD)
                setTextColor(if (isDark) Color.BLACK else Color.WHITE)
                setPadding(dp(ctx, 16f), dp(ctx, 8f), dp(ctx, 16f), dp(ctx, 8f))
                background = GradientDrawable().apply { setColor(accent); cornerRadius = dp(ctx, 10f).toFloat() }
                setOnClickListener {
                    val kw = kwInput.text?.toString()?.trim().orEmpty().ifBlank { "ping" }
                    val rep = replyInput.text?.toString()?.trim().orEmpty().ifBlank { "I'm busy right now, will reply soon." }
                    val cd = cdInput.text?.toString()?.trim()?.toIntOrNull()?.coerceIn(10, 86400) ?: 120
                    WhatsAppExtraUiFlags.autoReplyMode = selectedMode
                    WhatsAppExtraUiFlags.autoReplyKeyword = kw
                    WhatsAppExtraUiFlags.autoReplyText = rep
                    WhatsAppExtraUiFlags.autoReplyCooldownSec = cd
                    WhatsAppPrefs.putString(ctx, "auto_reply_mode", selectedMode)
                    WhatsAppPrefs.putString(ctx, "auto_reply_keyword", kw)
                    WhatsAppPrefs.putString(ctx, "auto_reply_text", rep)
                    WhatsAppPrefs.putString(ctx, "auto_reply_cooldown_sec", cd.toString())
                    onSaved()
                    dlg?.dismiss()
                }
            })
            dCard.addView(btnRow)
            dlg = android.app.AlertDialog.Builder(activity).setView(dCard).create().apply {
                window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                show()
                DialogLayoutHelper.applyResponsiveWindowWidth(window, ctx)
            }
        }

        fun showScheduleComposerDialog(hostAct: Activity, prefillTarget: String = "", prefillName: String = "", onDone: () -> Unit = {}) {
            showScheduleComposer(hostAct, prefillTarget, prefillName, onDone = onDone)
        }

        fun showSchedulerManagerDialog(onChanged: () -> Unit) {
            showSchedulerManager(activity, onChanged)
        }

        val automationCard = addSection("Automation & Tools")
        var refreshMuteChip: (() -> Unit)? = null
        refreshMuteChip = addRow(
            automationCard,
            "auto_mute_unknown",
            "Auto-mute unknown senders",
            "Silence incoming notifications from unsaved numbers",
            WhatsAppExtraUiFlags.autoMuteUnknown,
            isFirst = true,
            details = "Silences notification sound and vibration for incoming WhatsApp notifications based on the selected target.",
            subLabel = {
                if (WhatsAppExtraUiFlags.autoMuteTarget == "all") "Target: All notifications \u25BE" else "Target: Unknown (+...) \u25BE"
            },
            onSubClick = {
                showOptionSubmenu(
                    menuTitle = "Auto-mute target",
                    menuSubtitle = "Choose which incoming notifications to silence",
                    options = listOf(
                        Triple("unknown", "Unknown numbers", "Silences notifications from unsaved phone numbers starting with '+'"),
                        Triple("all", "All notifications", "Silences sound and vibration for all incoming WhatsApp notifications"),
                    ),
                    selectedValue = WhatsAppExtraUiFlags.autoMuteTarget,
                ) { value ->
                    WhatsAppExtraUiFlags.autoMuteTarget = value
                    WhatsAppPrefs.putString(ctx, "auto_mute_target", value)
                    refreshMuteChip?.invoke()
                }
            },
        ) {
            WhatsAppExtraUiFlags.autoMuteUnknown = it
        }
        var refreshSchedulerChip: (() -> Unit)? = null
        refreshSchedulerChip = addRow(
            automationCard,
            "message_scheduler",
            "Message scheduler",
            "Schedule WhatsApp messages up to 30 days ahead",
            WhatsAppExtraUiFlags.messageScheduler,
            details = "Schedule messages up to 30 days in advance from here or via ⋮ → Schedule message inside any chat. Keep WhatsApp in recent apps for on-time delivery.",
            subLabel = {
                val count = WhatsAppScheduler.listScheduled(ctx).size
                if (count > 0) "Manage ($count pending) \u25BE" else "Schedule & manage \u25BE"
            },
            onSubClick = {
                showSchedulerManagerDialog { refreshSchedulerChip?.invoke() }
            },
        ) {
            WhatsAppExtraUiFlags.messageScheduler = it
        }
        addRow(
            automationCard,
            "in_app_pdf_preview",
            "In-app PDF preview",
            "Preview PDF documents inside WhatsApp instead of an external app",
            WhatsAppExtraUiFlags.inAppPdfPreview,
            details = "Opens PDF documents in a built-in scrollable viewer inside WhatsApp, with an option to open externally if needed.",
        ) {
            WhatsAppExtraUiFlags.inAppPdfPreview = it
        }
        var refreshAutoReplyChip: (() -> Unit)? = null
        refreshAutoReplyChip = addRow(
            automationCard,
            "quick_auto_reply",
            "Quick auto-reply watcher",
            "Auto-reply via notification when incoming messages match",
            WhatsAppExtraUiFlags.quickAutoReply,
            details = "Monitors incoming WhatsApp notifications and automatically sends your configured reply using Android's quick-reply action (respecting cooldown).",
            subLabel = {
                val modeLabel = when (WhatsAppExtraUiFlags.autoReplyMode) {
                    "all" -> "All msgs"
                    "contains" -> "Contains '${WhatsAppExtraUiFlags.autoReplyKeyword}'"
                    else -> "Exact '${WhatsAppExtraUiFlags.autoReplyKeyword}'"
                }
                "Rule: $modeLabel \u25BE"
            },
            onSubClick = {
                showAutoReplyConfigDialog { refreshAutoReplyChip?.invoke() }
            },
        ) {
            WhatsAppExtraUiFlags.quickAutoReply = it
        }

        val abPropsCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(ctx, 14f).toFloat()
            }
            setPadding(dp(ctx, 16f), dp(ctx, 14f), dp(ctx, 16f), dp(ctx, 14f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(ctx, 10f) }
        }
        val abTextCol = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        abTextCol.addView(TextView(ctx).apply {
            text = "Manage Custom AB Props"
            textSize = 14.5f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            setTextColor(textPrimary)
        })
        abTextCol.addView(TextView(ctx).apply {
            WhatsAppAbPropsStore.syncFromPrefs(ctx)
            text = "Add, toggle, or remove boolean AB prop Flag IDs (${WhatsAppAbPropsStore.overrides.size} active)"
            textSize = 12f
            setTextColor(textSecondary)
        })
        abPropsCard.addView(abTextCol)
        abPropsCard.addView(TextView(ctx).apply {
            text = "›"
            textSize = 20f
            setTextColor(accent)
            setPadding(dp(ctx, 8f), 0, 0, 0)
        })
        abPropsCard.setOnClickListener {
            WhatsAppAbPropsStore.syncFromPrefs(ctx)
            val dRoot = DialogLayoutHelper.createMaxHeightLinearLayout(ctx, 0.78f).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(bgColor)
                    cornerRadius = dp(ctx, 20f).toFloat()
                }
                setPadding(dp(ctx, 20f), dp(ctx, 18f), dp(ctx, 20f), dp(ctx, 18f))
            }
            dRoot.addView(TextView(ctx).apply {
                text = "Custom AB Props Manager"
                textSize = 17f
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(textPrimary)
            })
            dRoot.addView(TextView(ctx).apply {
                text = "Add numeric AB prop Flag IDs to override ABPropsManager/getBoolean. Enable 'Beta AB props unlock' to apply."
                textSize = 12f
                setTextColor(textSecondary)
                setPadding(0, dp(ctx, 4f), 0, dp(ctx, 12f))
            })
            val inputRow = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, 0, 0, dp(ctx, 10f))
            }
            val idInput = android.widget.EditText(ctx).apply {
                hint = "Flag ID (e.g. 4981)"
                inputType = android.text.InputType.TYPE_CLASS_NUMBER
                setTextColor(textPrimary)
                setHintTextColor(textSecondary)
                textSize = 14f
                background = GradientDrawable().apply {
                    setColor(cardColor)
                    cornerRadius = dp(ctx, 10f).toFloat()
                }
                setPadding(dp(ctx, 12f), dp(ctx, 10f), dp(ctx, 12f), dp(ctx, 10f))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(ctx, 8f)
                }
            }
            val valSwitch = Switch(ctx).apply {
                isChecked = true
                thumbTintList = ColorStateList.valueOf(accent)
            }
            val addBtn = TextView(ctx).apply {
                text = "Add"
                textSize = 13.5f
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(if (isDark) Color.BLACK else Color.WHITE)
                gravity = Gravity.CENTER
                setPadding(dp(ctx, 14f), dp(ctx, 10f), dp(ctx, 14f), dp(ctx, 10f))
                background = GradientDrawable().apply {
                    setColor(accent)
                    cornerRadius = dp(ctx, 10f).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { marginStart = dp(ctx, 8f) }
            }
            inputRow.addView(idInput)
            inputRow.addView(valSwitch)
            inputRow.addView(addBtn)
            dRoot.addView(inputRow)

            val browseKnownBtn = TextView(ctx).apply {
                text = "Browse Known AB Props (with descriptions)"
                textSize = 13f
                setTypeface(Typeface.DEFAULT_BOLD)
                setTextColor(accent)
                gravity = Gravity.CENTER
                setPadding(dp(ctx, 12f), dp(ctx, 9f), dp(ctx, 12f), dp(ctx, 9f))
                background = GradientDrawable().apply {
                    cornerRadius = dp(ctx, 10f).toFloat()
                    setColor(Color.argb(24, Color.red(accent), Color.green(accent), Color.blue(accent)))
                    setStroke(dp(ctx, 1f).coerceAtLeast(1), Color.argb(80, Color.red(accent), Color.green(accent), Color.blue(accent)))
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply { bottomMargin = dp(ctx, 10f) }
            }
            dRoot.addView(browseKnownBtn)

            val listScroll = ScrollView(ctx)
            val listBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
            listScroll.addView(listBox)
            dRoot.addView(listScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

            fun renderPropsList() {
                listBox.removeAllViews()
                if (WhatsAppAbPropsStore.overrides.isEmpty() && WhatsAppAbPropsStore.recentObserved.isEmpty()) {
                    listBox.addView(TextView(ctx).apply {
                        text = "No custom AB props yet. Add a numeric Flag ID above or browse WhatsApp first to capture live queried IDs."
                        textSize = 12.5f
                        setTextColor(textSecondary)
                        setPadding(0, dp(ctx, 8f), 0, dp(ctx, 8f))
                    })
                    return
                }
                for ((id, enabled) in WhatsAppAbPropsStore.overrides.entries.sortedBy { it.key }) {
                    val itemRow = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(ctx, 12f), dp(ctx, 8f), dp(ctx, 12f), dp(ctx, 8f))
                        background = GradientDrawable().apply {
                            setColor(cardColor)
                            cornerRadius = dp(ctx, 10f).toFloat()
                        }
                        layoutParams = LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.MATCH_PARENT,
                            LinearLayout.LayoutParams.WRAP_CONTENT,
                        ).apply { bottomMargin = dp(ctx, 6f) }
                    }
                    itemRow.addView(TextView(ctx).apply {
                        text = "Flag #$id → $enabled"
                        textSize = 13.5f
                        setTextColor(textPrimary)
                        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    })
                    val rm = TextView(ctx).apply {
                        text = "Remove"
                        textSize = 12f
                        setTextColor(accent)
                        setPadding(dp(ctx, 8f), dp(ctx, 4f), dp(ctx, 4f), dp(ctx, 4f))
                        setOnClickListener {
                            WhatsAppAbPropsStore.overrides.remove(id)
                            WhatsAppAbPropsStore.save(ctx)
                            renderPropsList()
                        }
                    }
                    itemRow.addView(rm)
                    listBox.addView(itemRow)
                }
                val live = WhatsAppAbPropsStore.recentObserved.entries
                    .filter { !WhatsAppAbPropsStore.overrides.containsKey(it.key) }
                    .sortedBy { it.key }
                    .take(15)
                if (live.isNotEmpty()) {
                    listBox.addView(TextView(ctx).apply {
                        text = "RECENT QUERIED FLAGS (TAP TO ENABLE)"
                        textSize = 11f
                        setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                        setTextColor(accent)
                        setPadding(0, dp(ctx, 10f), 0, dp(ctx, 6f))
                    })
                    for ((id, curVal) in live) {
                        val liveRow = TextView(ctx).apply {
                            text = "Flag #$id (currently $curVal) — tap to set true"
                            textSize = 12.5f
                            setTextColor(textSecondary)
                            setPadding(dp(ctx, 10f), dp(ctx, 6f), dp(ctx, 10f), dp(ctx, 6f))
                            setOnClickListener {
                                WhatsAppAbPropsStore.overrides[id] = true
                                WhatsAppAbPropsStore.save(ctx)
                                renderPropsList()
                            }
                        }
                        listBox.addView(liveRow)
                    }
                }
            }
            renderPropsList()

            addBtn.setOnClickListener {
                val id = idInput.text?.toString()?.trim()?.toIntOrNull()
                if (id == null) {
                    Toast.makeText(ctx, "Enter a valid numeric Flag ID", Toast.LENGTH_SHORT).show()
                    return@setOnClickListener
                }
                WhatsAppAbPropsStore.overrides[id] = valSwitch.isChecked
                WhatsAppAbPropsStore.save(ctx)
                idInput.setText("")
                renderPropsList()
            }

            lateinit var abDialog: AlertDialog
            browseKnownBtn.setOnClickListener {
                val knownProps = listOf(
                    Triple(4981, "Voice Note Transcription (v1)", "Enables built-in voice message speech-to-text transcription UI."),
                    Triple(6432, "Voice Note Transcription (v2)", "Enables updated voice note transcription model & prompts."),
                    Triple(22904, "Pause WAMO Status Ads", "Marks WhatsApp Marketing/Ads (WAMO) status ad delivery as paused."),
                    Triple(14306, "Status Ads Gate", "Controls sponsored ad unit fetching in Updates/Status (set OFF to disable)."),
                    Triple(14862, "What's Happening Status Sending", "Enables posting 'What's Happening' quick status updates."),
                    Triple(15708, "New Text Status Composer", "Enables the redesigned text status composer UI."),
                    Triple(4497, "Home Menu Icons", "Shows icons next to items in the Home ⋮ overflow menu."),
                    Triple(2889, "Floating Action Menu", "Enables floating quick-action menu style in Chats."),
                    Triple(11528, "Custom Chat Filter '+' Chip", "Enables the '+' chip in the chat filter bar to create custom lists."),
                    Triple(7589, "HD Media Select Quality", "Enables high-quality media upload selector by default."),
                    Triple(5625, "Channel Media Auto-Delete", "Enables the option to auto-delete downloaded channel media."),
                    Triple(3575, "Animated Emojis", "Enables Lottie animated emoji playback in chats."),
                    Triple(13591, "Extended Media Preview", "Enables enhanced media preview controls."),
                    Triple(6798, "Enhanced Voice Playback", "Enables improved voice note waveform & playback controls."),
                    Triple(36628, "Audio-to-Sticker Conversion (1)", "Enables converting audio files into WhatsApp stickers."),
                    Triple(36629, "Audio-to-Sticker Conversion (2)", "Enables sticker audio playback & export support."),
                    Triple(39082, "Audio-to-Sticker Conversion (3)", "Enables audio sticker pack creation UI."),
                    Triple(40190, "Audio-to-Sticker Conversion (4)", "Enables audio sticker sharing in chats."),
                    Triple(43169, "Audio-to-Sticker Conversion (5)", "Enables audio sticker picker integration."),
                    Triple(44446, "Audio-to-Sticker Conversion (6)", "Enables extended audio sticker format support."),
                ).sortedBy { it.second.lowercase(Locale.ROOT) }
                val kRoot = DialogLayoutHelper.createMaxHeightLinearLayout(ctx, 0.78f).apply {
                    orientation = LinearLayout.VERTICAL
                    background = GradientDrawable().apply { setColor(bgColor); cornerRadius = dp(ctx, 20f).toFloat() }
                    setPadding(dp(ctx, 20f), dp(ctx, 18f), dp(ctx, 20f), dp(ctx, 16f))
                }
                kRoot.addView(TextView(ctx).apply {
                    text = "Known WhatsApp AB Props"
                    textSize = DialogLayoutHelper.resolveThemeTextSizeSp(ctx, android.R.attr.textAppearanceMedium, 16f)
                    setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                    setTextColor(textPrimary)
                })
                kRoot.addView(TextView(ctx).apply {
                    text = "Tap ON or OFF to add/update a flag in your Custom AB Props list (enable 'Beta AB props unlock' to apply)."
                    textSize = DialogLayoutHelper.resolveThemeTextSizeSp(ctx, android.R.attr.textAppearanceSmall, 12f)
                    setTextColor(textSecondary)
                    setPadding(0, dp(ctx, 2f), 0, dp(ctx, 10f))
                })
                val kScroll = ScrollView(ctx)
                val kBox = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
                kScroll.addView(kBox)
                kRoot.addView(kScroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
                fun renderKnown() {
                    kBox.removeAllViews()
                    for ((pid, pName, pDesc) in knownProps) {
                        val cur = WhatsAppAbPropsStore.overrides[pid]
                        val row = LinearLayout(ctx).apply {
                            orientation = LinearLayout.HORIZONTAL
                            gravity = Gravity.CENTER_VERTICAL
                            background = GradientDrawable().apply { setColor(cardColor); cornerRadius = dp(ctx, 12f).toFloat() }
                            setPadding(dp(ctx, 12f), dp(ctx, 10f), dp(ctx, 12f), dp(ctx, 10f))
                            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                                topMargin = dp(ctx, 6f)
                            }
                        }
                        val col = LinearLayout(ctx).apply {
                            orientation = LinearLayout.VERTICAL
                            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(ctx, 8f) }
                        }
                        col.addView(TextView(ctx).apply {
                            text = "#$pid • $pName"
                            textSize = 13.5f
                            setTypeface(Typeface.DEFAULT_BOLD)
                            setTextColor(textPrimary)
                        })
                        col.addView(TextView(ctx).apply {
                            text = pDesc
                            textSize = 11.5f
                            setTextColor(textSecondary)
                        })
                        fun makeToggleBtn(label: String, targetVal: Boolean): TextView {
                            val active = cur == targetVal
                            return TextView(ctx).apply {
                                text = label
                                textSize = 11.5f
                                setTypeface(Typeface.DEFAULT_BOLD)
                                setTextColor(if (active) (if (isDark) Color.BLACK else Color.WHITE) else textSecondary)
                                setPadding(dp(ctx, 9f), dp(ctx, 6f), dp(ctx, 9f), dp(ctx, 6f))
                                background = GradientDrawable().apply {
                                    cornerRadius = dp(ctx, 8f).toFloat()
                                    setColor(if (active) (if (targetVal) accent else 0xFFEF4444.toInt()) else bgColor)
                                }
                                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                                    marginStart = dp(ctx, 4f)
                                }
                                setOnClickListener {
                                    WhatsAppAbPropsStore.overrides[pid] = targetVal
                                    WhatsAppAbPropsStore.save(ctx)
                                    renderKnown()
                                    renderPropsList()
                                }
                            }
                        }
                        row.addView(col)
                        row.addView(makeToggleBtn("ON", true))
                        row.addView(makeToggleBtn("OFF", false))
                        kBox.addView(row)
                    }
                }
                renderKnown()
                var kDlg: AlertDialog? = null
                kRoot.addView(TextView(ctx).apply {
                    text = "Done"
                    textSize = 14f
                    setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                    setTextColor(accent)
                    gravity = Gravity.END
                    setPadding(dp(ctx, 12f), dp(ctx, 12f), dp(ctx, 4f), 0)
                    setOnClickListener { kDlg?.dismiss() }
                })
                kDlg = AlertDialog.Builder(activity).setView(kRoot).create().apply {
                    window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                    show()
                    DialogLayoutHelper.applyResponsiveWindowWidth(window, ctx)
                }
            }
            val closeAb = TextView(ctx).apply {
                text = str(R.string.wa_btn_close, "Close")
                textSize = 14f
                setTypeface(Typeface.DEFAULT, Typeface.BOLD)
                setTextColor(textPrimary)
                gravity = Gravity.END
                setPadding(dp(ctx, 12f), dp(ctx, 12f), dp(ctx, 4f), 0)
                setOnClickListener { abDialog.dismiss() }
            }
            dRoot.addView(closeAb)
            abDialog = AlertDialog.Builder(activity).setView(dRoot).create()
            abDialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            abDialog.show()
            DialogLayoutHelper.applyResponsiveWindowWidth(abDialog.window, ctx)
        }
        list.addView(abPropsCard)

        lateinit var dialog: AlertDialog
        val btnBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 18f), dp(ctx, 12f), dp(ctx, 18f), dp(ctx, 18f))
            setBackgroundColor(bgColor)
        }
        val closeBtn = TextView(ctx).apply {
            text = str(R.string.wa_btn_close, "Close")
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(textPrimary)
            gravity = Gravity.CENTER
            setPadding(dp(ctx, 20f), dp(ctx, 10f), dp(ctx, 20f), dp(ctx, 10f))
            background = GradientDrawable().apply {
                setColor(cardColor)
                cornerRadius = dp(ctx, 20f).toFloat()
            }
            setOnClickListener { dialog.dismiss() }
        }
        val restartBtn = TextView(ctx).apply {
            text = str(R.string.wa_btn_restart, "Restart WhatsApp")
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(dp(ctx, 20f), dp(ctx, 10f), dp(ctx, 20f), dp(ctx, 10f))
            background = GradientDrawable().apply {
                setColor(accent)
                cornerRadius = dp(ctx, 20f).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(ctx, 10f) }
            setOnClickListener {
                Toast.makeText(ctx, str(R.string.wa_toast_restarting, "Restarting WhatsApp…"), Toast.LENGTH_SHORT).show()
                val launch = ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)
                if (launch != null) {
                    launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    ctx.startActivity(launch)
                }
                activity.finishAffinity()
                exitProcess(0)
            }
        }
        btnBar.addView(closeBtn)
        btnBar.addView(restartBtn)
        root.addView(btnBar)

        dialog = AlertDialog.Builder(ctx).setView(root).create()
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        dialog.show()
        DialogLayoutHelper.applyResponsiveWindowWidth(dialog.window, ctx)
    }
}
