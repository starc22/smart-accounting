package help.smartbusiness.smartaccounting.activities;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.TextUtils;
import android.util.Log;
import android.view.MenuItem;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import help.smartbusiness.smartaccounting.R;
import help.smartbusiness.smartaccounting.db.AccountingDbHelper;

public class ReportActivity extends SmartAccountingActivity {

    private static final String TAG = ReportActivity.class.getSimpleName();

    // SharedPreferences keys – also read by MainActivity for the overdue badge
    public static final String PREFS_NAME = "help.smartbusiness.smartaccounting.preferences";
    public static final String PREF_DUE_ENABLED = "report.filter.due.enabled";
    public static final String PREF_DUE_AMOUNT = "report.filter.due.amount";
    public static final String PREF_DAYS_ENABLED = "report.filter.days.enabled";
    public static final String PREF_DAYS_COUNT = "report.filter.days.count";
    public static final int DEFAULT_DAYS = 30;

    private CheckBox mDueCheckbox, mDaysCheckbox;
    private EditText mDueAmount, mDaysCount;
    private Button mBtnInactive, mBtnAllDebtors, mBtnMonthly;
    private Spinner mMonthSpinner;
    private EditText mYearInput;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_report);

        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle(R.string.report_title);
        }

        mDueCheckbox = findViewById(R.id.filter_due_checkbox);
        mDaysCheckbox = findViewById(R.id.filter_days_checkbox);
        mDueAmount = findViewById(R.id.filter_due_amount);
        mDaysCount = findViewById(R.id.filter_days_count);
        mBtnInactive   = findViewById(R.id.btn_export_inactive);
        mBtnAllDebtors = findViewById(R.id.btn_export_all_debtors);
        mBtnMonthly    = findViewById(R.id.btn_export_monthly);
        mMonthSpinner  = findViewById(R.id.month_spinner);
        mYearInput     = findViewById(R.id.year_input);

        setUpMonthSpinner();
        loadPreferences();
        setUpListeners();
    }

    private void loadPreferences() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        boolean dueEnabled = prefs.getBoolean(PREF_DUE_ENABLED, false);
        boolean daysEnabled = prefs.getBoolean(PREF_DAYS_ENABLED, true);
        mDueCheckbox.setChecked(dueEnabled);
        mDaysCheckbox.setChecked(daysEnabled);
        float savedDue = prefs.getFloat(PREF_DUE_AMOUNT, 0f);
        mDueAmount.setText(savedDue > 0 ? String.format(Locale.getDefault(), "%.0f", savedDue) : "");
        mDaysCount.setText(String.valueOf(prefs.getInt(PREF_DAYS_COUNT, DEFAULT_DAYS)));
        mDueAmount.setEnabled(dueEnabled);
        mDaysCount.setEnabled(daysEnabled);
        updateExportButtonState();
    }

    private void savePreferences() {
        SharedPreferences.Editor ed = getSharedPreferences(PREFS_NAME, MODE_PRIVATE).edit();
        ed.putBoolean(PREF_DUE_ENABLED, mDueCheckbox.isChecked());
        ed.putBoolean(PREF_DAYS_ENABLED, mDaysCheckbox.isChecked());
        String dueStr = mDueAmount.getText().toString().trim();
        ed.putFloat(PREF_DUE_AMOUNT, dueStr.isEmpty() ? 0f : Float.parseFloat(dueStr));
        String daysStr = mDaysCount.getText().toString().trim();
        ed.putInt(PREF_DAYS_COUNT, daysStr.isEmpty() ? DEFAULT_DAYS : Integer.parseInt(daysStr));
        ed.apply();
    }

    private void setUpListeners() {
        CompoundButton.OnCheckedChangeListener toggle = (btn, checked) -> {
            mDueAmount.setEnabled(mDueCheckbox.isChecked());
            mDaysCount.setEnabled(mDaysCheckbox.isChecked());
            updateExportButtonState();
        };
        mDueCheckbox.setOnCheckedChangeListener(toggle);
        mDaysCheckbox.setOnCheckedChangeListener(toggle);

        mBtnInactive.setOnClickListener(v -> {
            if (!mDueCheckbox.isChecked() && !mDaysCheckbox.isChecked()) {
                Toast.makeText(this, R.string.report_filter_required, Toast.LENGTH_SHORT).show();
                return;
            }
            savePreferences();
            exportInactiveDebtors();
        });
        mBtnAllDebtors.setOnClickListener(v -> exportAllDebtors());
        mBtnMonthly.setOnClickListener(v -> exportMonthly());
    }

    private void updateExportButtonState() {
        mBtnInactive.setEnabled(mDueCheckbox.isChecked() || mDaysCheckbox.isChecked());
    }

    // -------------------------------------------------------------------------
    // Export: Inactive Debtors
    // -------------------------------------------------------------------------

    private void exportInactiveDebtors() {
        // Use customer_activity view directly — same approach as exportAllDebtors(),
        // avoids complex joins and TEXT>REAL comparison issues with rawQuery() args.
        StringBuilder where = new StringBuilder("due > 0");

        if (mDueCheckbox.isChecked()) {
            String dueStr = mDueAmount.getText().toString().trim();
            double dueRupees = dueStr.isEmpty() ? 0 : Double.parseDouble(dueStr);
            long duePaise = (long) (dueRupees * 100);
            where = new StringBuilder("due > " + duePaise);
        }

        if (mDaysCheckbox.isChecked()) {
            String daysStr = mDaysCount.getText().toString().trim();
            int days = daysStr.isEmpty() ? DEFAULT_DAYS : Integer.parseInt(daysStr);
            where.append(" AND (last_activity = '' OR last_activity < date('now', '-")
                 .append(days).append(" days'))");
        }

        String sql = "SELECT _id, name, address, due, last_activity"
                + " FROM " + AccountingDbHelper.CUSTOMER_ACTIVITY_VIEW
                + " WHERE " + where
                + " ORDER BY due DESC";

        final String finalSql = sql;
        final String[] args = new String[0];

        runInBackground(() -> {
            Cursor cursor = openDb().getReadableDatabase().rawQuery(finalSql, args);
            File file = createReportFile("inactive_debtors");
            if (file == null) { cursor.close(); return; }
            try (Writer w = csvWriter(file)) {
                w.write("﻿"); // BOM for Excel
                w.write("\"Name\",\"Address\",\"Amount Due (Rs)\",\"Last Transaction\",\"Days Since\"\n");
                while (cursor.moveToNext()) {
                    String name = safe(cursor.getString(cursor.getColumnIndex("name")));
                    String addr = safe(cursor.getString(cursor.getColumnIndex("address")));
                    double due = cursor.getDouble(cursor.getColumnIndex("due")) / 100.0;
                    String lastAct = safe(cursor.getString(cursor.getColumnIndex("last_activity")));
                    String days = daysSince(lastAct);
                    String lastActDisplay = lastAct.isEmpty() ? "Never" : lastAct;
                    w.write(q(name) + "," + q(addr) + ","
                            + String.format(Locale.getDefault(), "%.2f", due) + ","
                            + q(lastActDisplay) + "," + q(days) + "\n");
                }
            } catch (Exception e) {
                Log.e(TAG, "CSV write error", e);
                runOnUiThread(() -> showError());
                cursor.close();
                return;
            }
            cursor.close();
            shareFile(file);
        });
    }

    // -------------------------------------------------------------------------
    // Export: All Debtors
    // -------------------------------------------------------------------------

    private void exportAllDebtors() {
        String sql = "SELECT _id, name, address, due, last_activity"
                + " FROM " + AccountingDbHelper.CUSTOMER_ACTIVITY_VIEW
                + " WHERE due > 0"
                + " ORDER BY due DESC";

        runInBackground(() -> {
            Cursor cursor = openDb().getReadableDatabase().rawQuery(sql, null);
            File file = createReportFile("all_debtors");
            if (file == null) { cursor.close(); return; }
            try (Writer w = csvWriter(file)) {
                w.write("﻿");
                w.write("\"Name\",\"Address\",\"Amount Due (Rs)\",\"Last Transaction\",\"Days Since\"\n");
                while (cursor.moveToNext()) {
                    String name = safe(cursor.getString(cursor.getColumnIndex("name")));
                    String addr = safe(cursor.getString(cursor.getColumnIndex("address")));
                    double due = cursor.getDouble(cursor.getColumnIndex("due")) / 100.0;
                    String lastAct = safe(cursor.getString(cursor.getColumnIndex("last_activity")));
                    String days = daysSince(lastAct);
                    String lastActDisplay = lastAct.isEmpty() ? "Never" : lastAct;
                    w.write(q(name) + "," + q(addr) + ","
                            + String.format(Locale.getDefault(), "%.2f", due) + ","
                            + q(lastActDisplay) + "," + q(days) + "\n");
                }
            } catch (Exception e) {
                Log.e(TAG, "CSV write error", e);
                runOnUiThread(() -> showError());
                cursor.close();
                return;
            }
            cursor.close();
            shareFile(file);
        });
    }

    // -------------------------------------------------------------------------
    // Export: Never Transacted
    // -------------------------------------------------------------------------

    private void exportNeverTransacted() {
        String sql = "SELECT c._id, c.name, c.address"
                + " FROM customers c"
                + " WHERE c._id NOT IN (SELECT DISTINCT c_id FROM purchases)"
                + " AND c._id NOT IN (SELECT DISTINCT c_id FROM credits)"
                + " ORDER BY c.name";

        runInBackground(() -> {
            Cursor cursor = openDb().getReadableDatabase().rawQuery(sql, null);
            File file = createReportFile("never_transacted");
            if (file == null) { cursor.close(); return; }
            try (Writer w = csvWriter(file)) {
                w.write("﻿");
                w.write("\"Name\",\"Address\"\n");
                while (cursor.moveToNext()) {
                    String name = safe(cursor.getString(cursor.getColumnIndex("name")));
                    String addr = safe(cursor.getString(cursor.getColumnIndex("address")));
                    w.write(q(name) + "," + q(addr) + "\n");
                }
            } catch (Exception e) {
                Log.e(TAG, "CSV write error", e);
                runOnUiThread(() -> showError());
                cursor.close();
                return;
            }
            cursor.close();
            shareFile(file);
        });
    }

    // -------------------------------------------------------------------------
    // Monthly export
    // -------------------------------------------------------------------------

    private static final String[] MONTH_NAMES = {
            "January", "February", "March", "April", "May", "June",
            "July", "August", "September", "October", "November", "December"
    };

    private void setUpMonthSpinner() {
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, MONTH_NAMES);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        mMonthSpinner.setAdapter(adapter);
        // Default to current month/year
        Calendar now = Calendar.getInstance();
        mMonthSpinner.setSelection(now.get(Calendar.MONTH));
        mYearInput.setText(String.valueOf(now.get(Calendar.YEAR)));
    }

    private void exportMonthly() {
        String yearStr = mYearInput.getText().toString().trim();
        if (yearStr.length() != 4) {
            Toast.makeText(this, R.string.report_year_invalid, Toast.LENGTH_SHORT).show();
            return;
        }
        int year  = Integer.parseInt(yearStr);
        int month = mMonthSpinner.getSelectedItemPosition() + 1; // 1-based

        // Build date range: first day to last day of the selected month
        Calendar cal = Calendar.getInstance();
        cal.set(year, month - 1, 1);
        String startDate = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(cal.getTime());
        cal.add(Calendar.MONTH, 1);
        cal.add(Calendar.DAY_OF_MONTH, -1);
        String endDate = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(cal.getTime());

        String monthLabel = MONTH_NAMES[month - 1] + "_" + year;

        String sql = "SELECT c.name, t.date, t.type, t.amount, t.remarks"
                + " FROM ("
                + "  SELECT c_id, date, type, amount, remarks FROM "
                + AccountingDbHelper.CALCULATED_PURCHASE_VIEW
                + "  UNION ALL"
                + "  SELECT c_id, date, type, amount, remarks FROM "
                + AccountingDbHelper.TABLE_CREDIT
                + " ) t"
                + " JOIN " + AccountingDbHelper.TABLE_CUSTOMER + " c ON t.c_id = c._id"
                + " WHERE t.date >= ? AND t.date <= ?"
                + " ORDER BY t.date, c.name";

        runInBackground(() -> {
            Cursor cursor = openDb().getReadableDatabase().rawQuery(sql,
                    new String[]{startDate, endDate});
            File file = createReportFile("monthly_" + monthLabel);
            if (file == null) { cursor.close(); return; }
            double totalSold = 0, totalBought = 0, totalCredit = 0, totalDebit = 0;
            try (Writer w = csvWriter(file)) {
                w.write("﻿");
                w.write("\"Customer\",\"Date\",\"Type\",\"Amount (Rs)\",\"Remarks\"\n");
                while (cursor.moveToNext()) {
                    String name    = safe(cursor.getString(cursor.getColumnIndex("name")));
                    String date    = safe(cursor.getString(cursor.getColumnIndex("date")));
                    String type    = safe(cursor.getString(cursor.getColumnIndex("type")));
                    double amount  = cursor.getDouble(cursor.getColumnIndex("amount")) / 100.0;
                    String remarks = safe(cursor.getString(cursor.getColumnIndex("remarks")));
                    w.write(q(name) + "," + q(date) + "," + q(type) + ","
                            + String.format(Locale.getDefault(), "%.2f", amount) + ","
                            + q(remarks) + "\n");
                    // Accumulate totals
                    switch (type) {
                        case "sell":   totalSold   += amount; break;
                        case "buy":    totalBought += amount; break;
                        case "credit": totalCredit += amount; break;
                        case "debit":  totalDebit  += amount; break;
                    }
                }
                // Summary rows at the bottom
                w.write("\n");
                w.write("\"TOTAL SOLD\",,," + String.format(Locale.getDefault(), "%.2f", totalSold) + ",\n");
                w.write("\"TOTAL BOUGHT\",,," + String.format(Locale.getDefault(), "%.2f", totalBought) + ",\n");
                w.write("\"TOTAL CREDIT RECEIVED\",,," + String.format(Locale.getDefault(), "%.2f", totalCredit) + ",\n");
                w.write("\"TOTAL DEBIT GIVEN\",,," + String.format(Locale.getDefault(), "%.2f", totalDebit) + ",\n");
            } catch (Exception e) {
                Log.e(TAG, "Monthly CSV error", e);
                runOnUiThread(() -> showError());
                cursor.close();
                return;
            }
            cursor.close();
            shareFile(file);
        });
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private AccountingDbHelper mDbHelper;

    private AccountingDbHelper openDb() {
        if (mDbHelper == null) {
            mDbHelper = new AccountingDbHelper(this,
                    AccountingDbHelper.DATABASE_NAME, null, AccountingDbHelper.DATABASE_VERSION);
        }
        return mDbHelper;
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (mDbHelper != null) {
            mDbHelper.close();
            mDbHelper = null;
        }
    }

    private void runInBackground(Runnable task) {
        new Thread(task).start();
    }

    private File createReportFile(String prefix) {
        File dir = getExternalFilesDir("reports");
        if (dir == null) {
            runOnUiThread(() -> showError());
            return null;
        }
        dir.mkdirs();
        String timestamp = new SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(new Date());
        return new File(dir, prefix + "_" + timestamp + ".csv");
    }

    private Writer csvWriter(File file) throws Exception {
        return new OutputStreamWriter(new FileOutputStream(file), "UTF-8");
    }

    private void shareFile(File file) {
        if (file.length() == 0) {
            runOnUiThread(() -> Toast.makeText(this, R.string.report_csv_empty, Toast.LENGTH_LONG).show());
            return;
        }
        // 1. Save to device Downloads folder
        saveToDownloads(file);
        // 2. Also show share sheet for Drive / WhatsApp etc.
        Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", file);
        Intent intent = new Intent(Intent.ACTION_SEND);
        intent.setType("text/csv");
        intent.putExtra(Intent.EXTRA_STREAM, uri);
        intent.putExtra(Intent.EXTRA_SUBJECT, file.getName());
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        runOnUiThread(() -> startActivity(Intent.createChooser(intent, getString(R.string.report_share_title))));
    }

    private void saveToDownloads(File csvFile) {
        String fileName = csvFile.getName();
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
                values.put(MediaStore.Downloads.MIME_TYPE, "text/csv");
                values.put(MediaStore.Downloads.IS_PENDING, 1);
                ContentResolver resolver = getContentResolver();
                Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
                if (uri != null) {
                    try (OutputStream os = resolver.openOutputStream(uri);
                         InputStream is = new FileInputStream(csvFile)) {
                        byte[] buf = new byte[4096];
                        int len;
                        while ((len = is.read(buf)) > 0) os.write(buf, 0, len);
                    }
                    values.clear();
                    values.put(MediaStore.Downloads.IS_PENDING, 0);
                    resolver.update(uri, values, null, null);
                    runOnUiThread(() -> Toast.makeText(this,
                            "Saved to Downloads: " + fileName, Toast.LENGTH_LONG).show());
                }
            } else {
                java.io.File downloadsDir =
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                java.io.File dest = new java.io.File(downloadsDir, fileName);
                try (InputStream is = new FileInputStream(csvFile);
                     OutputStream os = new java.io.FileOutputStream(dest)) {
                    byte[] buf = new byte[4096];
                    int len;
                    while ((len = is.read(buf)) > 0) os.write(buf, 0, len);
                }
                runOnUiThread(() -> Toast.makeText(this,
                        "Saved to Downloads: " + fileName, Toast.LENGTH_LONG).show());
            }
        } catch (Exception e) {
            Log.e(TAG, "saveToDownloads error", e);
        }
    }

    private void showError() {
        Toast.makeText(this, R.string.report_csv_error, Toast.LENGTH_LONG).show();
    }

    /** Wrap value in CSV double-quotes, escaping internal quotes. */
    private static String q(String val) {
        if (val == null) val = "";
        return "\"" + val.replace("\"", "\"\"") + "\"";
    }

    private static String safe(String val) {
        return val == null ? "" : val;
    }

    private static String daysSince(String sqliteDate) {
        if (TextUtils.isEmpty(sqliteDate)) return "Never transacted";
        try {
            SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault());
            Date then = sdf.parse(sqliteDate);
            long diff = System.currentTimeMillis() - then.getTime();
            return String.valueOf(diff / (1000L * 60 * 60 * 24));
        } catch (ParseException e) {
            return "";
        }
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) {
            onBackPressed();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
