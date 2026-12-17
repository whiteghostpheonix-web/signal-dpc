package ug.co.signalelectronics.devicefinance

import android.app.DatePickerDialog
import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONObject
import java.text.NumberFormat
import java.util.Calendar
import java.util.Locale

class RepaymentActivity : AppCompatActivity() {
    private var imei = ""
    private var firstDueDate = ""
    private val money = NumberFormat.getNumberInstance(Locale("en", "UG"))

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_repayment)
        imei = intent.getStringExtra("imei")?.trim().orEmpty()
        if (imei.isBlank()) {
            Toast.makeText(this, "Device identity is not ready. Reopen the app.", Toast.LENGTH_LONG).show()
            finish()
            return
        }

        findViewById<Button>(R.id.repaymentPayNow).setOnClickListener {
            startActivity(Intent(this, PaymentActivity::class.java).putExtra("imei", imei))
        }

        val frequency = findViewById<Spinner>(R.id.repaymentFrequency)
        frequency.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            listOf("Monthly", "Weekly", "Daily")
        )
        val dateButton = findViewById<Button>(R.id.repaymentFirstDate)
        val calendar = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 7) }
        setFirstDate(calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH), calendar.get(Calendar.DAY_OF_MONTH))
        dateButton.setOnClickListener {
            val minimumDate = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }
            DatePickerDialog(
                this,
                { _, year, month, day -> setFirstDate(year, month, day) },
                calendar.get(Calendar.YEAR),
                calendar.get(Calendar.MONTH),
                calendar.get(Calendar.DAY_OF_MONTH)
            ).apply { datePicker.minDate = minimumDate.timeInMillis }.show()
        }

        findViewById<Button>(R.id.repaymentSubmit).setOnClickListener {
            val count = findViewById<EditText>(R.id.repaymentCount).text.toString().trim().toIntOrNull()
            val reason = findViewById<EditText>(R.id.repaymentReason).text.toString().trim()
            if (count == null || count !in 1..120) {
                Toast.makeText(this, "Enter between 1 and 120 instalments.", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            if (reason.length < 10) {
                Toast.makeText(this, "Please explain the reason in at least 10 characters.", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            val button = findViewById<Button>(R.id.repaymentSubmit)
            button.isEnabled = false
            ApiClient.submitRepaymentChange(
                this,
                imei,
                frequency.selectedItem.toString().lowercase(Locale.ROOT),
                count,
                firstDueDate,
                reason
            ) { success, message ->
                runOnUiThread {
                    button.isEnabled = true
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                    if (success) {
                        findViewById<EditText>(R.id.repaymentReason).text.clear()
                        findViewById<EditText>(R.id.repaymentCount).text.clear()
                        loadHistory()
                    }
                }
            }
        }
        loadHistory()
    }

    private fun setFirstDate(year: Int, month: Int, day: Int) {
        firstDueDate = String.format(Locale.US, "%04d-%02d-%02d", year, month + 1, day)
        findViewById<Button>(R.id.repaymentFirstDate).text = "First instalment: $firstDueDate"
    }

    private fun formatUgx(value: Long): String = "UGX ${money.format(value)}"

    private fun loadHistory() {
        ApiClient.fetchRepaymentHistory(this, imei) { payload ->
            runOnUiThread {
                if (payload == null) {
                    findViewById<TextView>(R.id.repaymentSummary).text =
                        "Could not load your payment details. Check your internet connection and try again."
                    return@runOnUiThread
                }
                renderHistory(payload)
            }
        }
    }

    private fun renderHistory(payload: JSONObject) {
        val plan = payload.optJSONObject("plan")
        val summary = payload.optJSONObject("summary")
        findViewById<TextView>(R.id.repaymentPlan).text =
            plan?.optString("plan_name")?.takeIf { it.isNotBlank() } ?: "Your payment plan"
        val paid = summary?.optLong("paid_ugx", 0L) ?: 0L
        val balance = summary?.optLong("balance_ugx", 0L) ?: 0L
        val total = summary?.optLong("total_amount_ugx", 0L) ?: 0L
        findViewById<TextView>(R.id.repaymentSummary).text = if (plan == null || payload.optJSONArray("schedules")?.length() == 0) {
            "Your approved device payment plan has not been assigned yet. Please contact the retailer or administrator. Payments will appear here after the plan and instalment schedule are linked."
        } else {
            "Total plan: ${formatUgx(total)}\nPaid so far: ${formatUgx(paid)}\nOutstanding: ${formatUgx(balance)}\n\nA schedule change never erases payments already received."
        }
        val payNow = findViewById<Button>(R.id.repaymentPayNow)
        payNow.isEnabled = balance > 0L && plan != null
        payNow.text = if (plan?.optInt("has_deposit", 0) == 1 && paid == 0L) {
            "PAY INITIAL DEPOSIT"
        } else {
            "PAY NEXT INSTALMENT"
        }

        val schedule = payload.optJSONArray("schedules")
        val scheduleLines = mutableListOf<String>()
        if (schedule != null) {
            for (i in 0 until schedule.length()) {
                val row = schedule.optJSONObject(i) ?: continue
                val due = row.optString("due_date", "Date not set")
                val amount = row.optLong("amount_due_ugx", 0L)
                val paidAmount = row.optLong("amount_paid_ugx", 0L)
                val status = row.optString("status", "pending").replace('_', ' ')
                scheduleLines.add("$due  •  ${formatUgx(amount)}  •  paid ${formatUgx(paidAmount)}  •  $status")
            }
        }
        findViewById<TextView>(R.id.repaymentSchedule).text =
            scheduleLines.takeIf { it.isNotEmpty() }?.joinToString("\n\n")
                ?: "No instalment records are available yet."

        val transactions = payload.optJSONArray("transactions")
        val transactionLines = mutableListOf<String>()
        if (transactions != null) {
            for (i in 0 until transactions.length()) {
                val row = transactions.optJSONObject(i) ?: continue
                transactionLines.add(
                    row.optString("created_at", row.optString("paid_at", "Date pending")) +
                        "  •  " + formatUgx(row.optLong("amount_ugx", 0L)) +
                        "\nStatus: " + row.optString("status", "unknown") +
                        "  •  " + row.optString("provider", "RohoPay") +
                        "\nReference: " + row.optString("reference", "Pending reference")
                )
            }
        }
        findViewById<TextView>(R.id.repaymentTransactions).text =
            transactionLines.takeIf { it.isNotEmpty() }?.joinToString("\n\n────────────\n\n")
                ?: "No payment attempts have been recorded yet."

        val requests = payload.optJSONArray("repayment_change_requests")
        val requestLines = mutableListOf<String>()
        if (requests != null) {
            for (i in 0 until requests.length()) {
                val row = requests.optJSONObject(i) ?: continue
                requestLines.add(
                    "${row.optString("created_at")}\nStatus: ${row.optString("status")}  •  ${row.optString("requested_frequency")}\nRequested instalments: ${row.optInt("requested_installment_count")}  •  ${formatUgx(row.optLong("outstanding_balance_ugx"))}" +
                        row.optString("decision_reason").takeIf { it.isNotBlank() }?.let { "\nAdmin note: $it" }.orEmpty()
                )
            }
        }
        findViewById<TextView>(R.id.repaymentRequests).text =
            requestLines.takeIf { it.isNotEmpty() }?.joinToString("\n\n────────────\n\n")
                ?: "No previous schedule-change requests."
    }
}
