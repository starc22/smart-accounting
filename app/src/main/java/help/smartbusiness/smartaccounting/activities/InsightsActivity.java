package help.smartbusiness.smartaccounting.activities;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Log;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.text.NumberFormat;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import help.smartbusiness.smartaccounting.R;
import help.smartbusiness.smartaccounting.SmartAccounting;
import help.smartbusiness.smartaccounting.db.AccountingDbHelper;

public class InsightsActivity extends SmartAccountingActivity {

    private static final String TAG = InsightsActivity.class.getSimpleName();
    private static final int TOP_N = 7;

    /** Whole rupees with Indian digit grouping, e.g. ₹5,00,000. Used on the UI thread only. */
    private final NumberFormat mRupees = createRupeeFormat();

    private LinearLayout mTopDebtorsContainer;
    private LinearLayout mTopCreditorsContainer;
    private LinearLayout mAgingContainer;
    private TextView mTopDebtorsEmpty;
    private TextView mTopCreditorsEmpty;

    private AccountingDbHelper mDbHelper;

    // -------------------------------------------------------------------------
    // Lifecycle
    // -------------------------------------------------------------------------

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_insights);

        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle(R.string.action_insights);
        }

        mTopDebtorsContainer  = findViewById(R.id.top_debtors_container);
        mTopCreditorsContainer = findViewById(R.id.top_creditors_container);
        mAgingContainer        = findViewById(R.id.aging_container);
        mTopDebtorsEmpty      = findViewById(R.id.top_debtors_empty);
        mTopCreditorsEmpty    = findViewById(R.id.top_creditors_empty);

        findViewById(R.id.btn_export_aging).setOnClickListener(v -> exportAgingCsv());
    }

    @Override
    protected void onResume() {
        super.onResume();
        openDb();
        loadData();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (mDbHelper != null) { mDbHelper.close(); mDbHelper = null; }
    }

    // -------------------------------------------------------------------------
    // Data loading
    // -------------------------------------------------------------------------

    private void openDb() {
        if (mDbHelper == null) {
            mDbHelper = new AccountingDbHelper(this,
                    AccountingDbHelper.DATABASE_NAME, null, AccountingDbHelper.DATABASE_VERSION);
        }
    }

    private void loadData() {
        new Thread(() -> {
            List<CustomerRow> debtors  = queryTopRows(true);
            List<CustomerRow> creditors = queryTopRows(false);
            double[] debtorTotals   = queryTotals(true);
            double[] creditorTotals = queryTotals(false);
            List<AgingRow>    aging    = queryAging();
            runOnUiThread(() -> {
                populateCustomerList(mTopDebtorsContainer, mTopDebtorsEmpty, debtors, debtorTotals, true);
                populateCustomerList(mTopCreditorsContainer, mTopCreditorsEmpty, creditors, creditorTotals, false);
                populateAgingTable(aging);
            });
        }).start();
    }

    /** @param debtors true = due > 0 (owes you), false = due < 0 (you owe them) */
    private List<CustomerRow> queryTopRows(boolean debtors) {
        String sql = "SELECT _id, name, address, due"
                + " FROM " + AccountingDbHelper.CUSTOMER_ACTIVITY_VIEW
                + (debtors ? " WHERE due > 0 ORDER BY due DESC"
                           : " WHERE due < 0 ORDER BY due ASC")
                + " LIMIT " + TOP_N;
        Cursor c = mDbHelper.getReadableDatabase().rawQuery(sql, null);
        List<CustomerRow> list = new ArrayList<>();
        while (c.moveToNext()) {
            list.add(new CustomerRow(
                    c.getLong(c.getColumnIndex("_id")),
                    c.getString(c.getColumnIndex("name")),
                    c.getDouble(c.getColumnIndex("due"))));
        }
        c.close();
        return list;
    }

    /** @return {number of customers, total due in paise} over all debtors or all creditors. */
    private double[] queryTotals(boolean debtors) {
        String sql = "SELECT COUNT(*), COALESCE(SUM(due), 0)"
                + " FROM " + AccountingDbHelper.CUSTOMER_ACTIVITY_VIEW
                + (debtors ? " WHERE due > 0" : " WHERE due < 0");
        Cursor c = mDbHelper.getReadableDatabase().rawQuery(sql, null);
        double[] totals = {0, 0};
        if (c.moveToFirst()) {
            totals[0] = c.getInt(0);
            totals[1] = c.getDouble(1);
        }
        c.close();
        return totals;
    }

    private List<AgingRow> queryAging() {
        String sql = "SELECT"
                + " CASE"
                + "  WHEN last_activity = '' THEN 5"
                + "  WHEN CAST(julianday('now') - julianday(last_activity) AS INTEGER) <= 30 THEN 1"
                + "  WHEN CAST(julianday('now') - julianday(last_activity) AS INTEGER) <= 60 THEN 2"
                + "  WHEN CAST(julianday('now') - julianday(last_activity) AS INTEGER) <= 90 THEN 3"
                + "  ELSE 4"
                + " END AS bucket_order,"
                + " CASE"
                + "  WHEN last_activity = '' THEN 'Never transacted'"
                + "  WHEN CAST(julianday('now') - julianday(last_activity) AS INTEGER) <= 30 THEN '0–30 days'"
                + "  WHEN CAST(julianday('now') - julianday(last_activity) AS INTEGER) <= 60 THEN '31–60 days'"
                + "  WHEN CAST(julianday('now') - julianday(last_activity) AS INTEGER) <= 90 THEN '61–90 days'"
                + "  ELSE '90+ days'"
                + " END AS bucket,"
                + " COUNT(*) AS cust_count,"
                + " SUM(due) AS total_due"
                + " FROM " + AccountingDbHelper.CUSTOMER_ACTIVITY_VIEW
                + " WHERE due > 0"
                + " GROUP BY bucket_order"
                + " ORDER BY bucket_order";
        Cursor c = mDbHelper.getReadableDatabase().rawQuery(sql, null);
        List<AgingRow> list = new ArrayList<>();
        while (c.moveToNext()) {
            list.add(new AgingRow(
                    c.getString(c.getColumnIndex("bucket")),
                    c.getInt(c.getColumnIndex("cust_count")),
                    c.getDouble(c.getColumnIndex("total_due"))));
        }
        c.close();
        return list;
    }

    // -------------------------------------------------------------------------
    // UI population
    // -------------------------------------------------------------------------

    private void populateCustomerList(LinearLayout container, TextView emptyView,
                                      List<CustomerRow> rows, double[] totals,
                                      boolean positiveIsGood) {
        container.removeAllViews();
        if (rows.isEmpty()) {
            emptyView.setVisibility(View.VISIBLE);
            return;
        }
        emptyView.setVisibility(View.GONE);
        double shownDue = 0;
        for (int i = 0; i < rows.size(); i++) {
            CustomerRow row = rows.get(i);
            shownDue += row.due;
            View v = buildCustomerRowView(i + 1, row, positiveIsGood);
            container.addView(v);
        }
        int moreCount = (int) totals[0] - rows.size();
        if (moreCount > 0) {
            double moreRupees = Math.abs(totals[1] - shownDue) / 100.0;
            TextView moreTv = new TextView(this);
            moreTv.setText(getString(R.string.insights_more_format, moreCount, mRupees.format(moreRupees)));
            moreTv.setTextAppearance(this, android.R.style.TextAppearance_Small);
            moreTv.setPadding(dp(32), dp(8), 0, 0);
            container.addView(moreTv);
        }
    }

    private View buildCustomerRowView(int rank, CustomerRow row, boolean positiveIsGood) {
        LinearLayout ll = new LinearLayout(this);
        ll.setOrientation(LinearLayout.HORIZONTAL);
        ll.setPadding(0, 8, 0, 8);

        // Rank
        TextView rankTv = new TextView(this);
        rankTv.setText(String.valueOf(rank));
        rankTv.setTypeface(null, Typeface.BOLD);
        rankTv.setMinWidth(dp(32));
        rankTv.setTextAppearance(this, android.R.style.TextAppearance_Medium);

        // Name
        TextView nameTv = new TextView(this);
        nameTv.setText(row.name);
        nameTv.setTextAppearance(this, android.R.style.TextAppearance_Medium);
        LinearLayout.LayoutParams nameParams =
                new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        nameTv.setLayoutParams(nameParams);

        // Amount
        double absAmount = Math.abs(row.due) / 100.0;
        TextView amtTv = new TextView(this);
        amtTv.setText(mRupees.format(absAmount));
        amtTv.setGravity(Gravity.END);
        amtTv.setTypeface(null, Typeface.BOLD);
        amtTv.setTextColor(positiveIsGood ? Color.parseColor("#C62828") : Color.parseColor("#1565C0"));
        amtTv.setTextAppearance(this, android.R.style.TextAppearance_Medium);

        ll.addView(rankTv);
        ll.addView(nameTv);
        ll.addView(amtTv);

        // Tap → open transaction list
        long customerId = row.id;
        ll.setBackgroundResource(android.R.drawable.list_selector_background);
        ll.setClickable(true);
        ll.setFocusable(true);
        ll.setOnClickListener(v ->
                startActivity(new Intent(this, TransactionListActivity.class)
                        .putExtra(TransactionListActivity.CUSTOMER_ID, customerId)));

        // Divider
        LinearLayout wrapper = new LinearLayout(this);
        wrapper.setOrientation(LinearLayout.VERTICAL);
        wrapper.addView(ll);

        View divider = new View(this);
        divider.setBackgroundColor(Color.parseColor("#E0E0E0"));
        LinearLayout.LayoutParams dp =
                new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1);
        dp.setMargins(dp(32), 0, 0, 0);
        divider.setLayoutParams(dp);
        wrapper.addView(divider);
        return wrapper;
    }

    private void populateAgingTable(List<AgingRow> rows) {
        mAgingContainer.removeAllViews();
        for (AgingRow row : rows) {
            LinearLayout ll = new LinearLayout(this);
            ll.setOrientation(LinearLayout.HORIZONTAL);
            ll.setPadding(0, 6, 0, 6);

            TextView bucketTv = new TextView(this);
            bucketTv.setText(row.bucket);
            bucketTv.setTextAppearance(this, android.R.style.TextAppearance_Small);
            LinearLayout.LayoutParams bp =
                    new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 2f);
            bucketTv.setLayoutParams(bp);

            TextView countTv = new TextView(this);
            countTv.setText(String.valueOf(row.count));
            countTv.setGravity(Gravity.END);
            countTv.setTextAppearance(this, android.R.style.TextAppearance_Small);
            LinearLayout.LayoutParams cp =
                    new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            countTv.setLayoutParams(cp);

            TextView totalTv = new TextView(this);
            double rupees = row.totalDue / 100.0;
            totalTv.setText(mRupees.format(rupees));
            totalTv.setGravity(Gravity.END);
            totalTv.setTypeface(null, Typeface.BOLD);
            totalTv.setTextColor(Color.parseColor("#C62828"));
            totalTv.setTextAppearance(this, android.R.style.TextAppearance_Small);
            LinearLayout.LayoutParams tp =
                    new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 2f);
            totalTv.setLayoutParams(tp);

            ll.addView(bucketTv);
            ll.addView(countTv);
            ll.addView(totalTv);
            mAgingContainer.addView(ll);
        }
    }

    // -------------------------------------------------------------------------
    // Aging CSV export
    // -------------------------------------------------------------------------

    private void exportAgingCsv() {
        String sql = "SELECT name, address, due, last_activity,"
                + " CASE"
                + "  WHEN last_activity = '' THEN 'Never transacted'"
                + "  WHEN CAST(julianday('now') - julianday(last_activity) AS INTEGER) <= 30 THEN '0-30 days'"
                + "  WHEN CAST(julianday('now') - julianday(last_activity) AS INTEGER) <= 60 THEN '31-60 days'"
                + "  WHEN CAST(julianday('now') - julianday(last_activity) AS INTEGER) <= 90 THEN '61-90 days'"
                + "  ELSE '90+ days'"
                + " END AS aging_bucket,"
                + " CASE"
                + "  WHEN last_activity = '' THEN 9999"
                + "  ELSE CAST(julianday('now') - julianday(last_activity) AS INTEGER)"
                + " END AS days_since"
                + " FROM " + AccountingDbHelper.CUSTOMER_ACTIVITY_VIEW
                + " WHERE due > 0"
                + " ORDER BY days_since DESC";

        new Thread(() -> {
            openDb();
            Cursor c = mDbHelper.getReadableDatabase().rawQuery(sql, null);
            File dir = getExternalFilesDir("reports");
            if (dir == null) {
                runOnUiThread(() -> Toast.makeText(this, R.string.report_csv_error, Toast.LENGTH_LONG).show());
                c.close();
                return;
            }
            dir.mkdirs();
            String ts = new SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(new Date());
            File file = new File(dir, "aging_report_" + ts + ".csv");
            try (Writer w = new OutputStreamWriter(new FileOutputStream(file), "UTF-8")) {
                w.write("﻿");
                w.write("\"Name\",\"Address\",\"Amount Due (Rs)\",\"Last Transaction\",\"Days Since\",\"Aging Bucket\"\n");
                while (c.moveToNext()) {
                    String name     = safe(c.getString(c.getColumnIndex("name")));
                    String addr     = safe(c.getString(c.getColumnIndex("address")));
                    double due      = c.getDouble(c.getColumnIndex("due")) / 100.0;
                    String lastAct  = safe(c.getString(c.getColumnIndex("last_activity")));
                    int daysSince   = c.getInt(c.getColumnIndex("days_since"));
                    String bucket   = safe(c.getString(c.getColumnIndex("aging_bucket")));
                    String daysStr  = daysSince >= 9999 ? "Never transacted" : String.valueOf(daysSince);
                    String lastDisp = lastAct.isEmpty() ? "Never" : lastAct;
                    w.write(q(name) + "," + q(addr) + ","
                            + String.format(Locale.getDefault(), "%.2f", due) + ","
                            + q(lastDisp) + "," + q(daysStr) + "," + q(bucket) + "\n");
                }
            } catch (Exception e) {
                Log.e(TAG, "Aging CSV error", e);
                runOnUiThread(() -> Toast.makeText(this, R.string.report_csv_error, Toast.LENGTH_LONG).show());
                c.close();
                return;
            }
            c.close();

            if (file.length() == 0) {
                runOnUiThread(() -> Toast.makeText(this, R.string.report_csv_empty, Toast.LENGTH_LONG).show());
                return;
            }
            saveToDownloads(file);
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", file);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("text/csv");
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.putExtra(Intent.EXTRA_SUBJECT, "Aging Report");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            runOnUiThread(() -> startActivity(Intent.createChooser(intent,
                    getString(R.string.report_share_title))));
        }).start();
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private int dp(int dp) {
        return Math.round(dp * getResources().getDisplayMetrics().density);
    }

    private static NumberFormat createRupeeFormat() {
        NumberFormat format = NumberFormat.getCurrencyInstance(SmartAccounting.getAppLocale());
        format.setMinimumFractionDigits(0);
        format.setMaximumFractionDigits(0);
        return format;
    }

    private static String q(String val) {
        if (val == null) val = "";
        return "\"" + val.replace("\"", "\"\"") + "\"";
    }

    private static String safe(String val) {
        return val == null ? "" : val;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) { onBackPressed(); return true; }
        return super.onOptionsItemSelected(item);
    }

    private void saveToDownloads(java.io.File csvFile) {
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
                java.io.File dest = new java.io.File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), fileName);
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

    // -------------------------------------------------------------------------
    // Data models
    // -------------------------------------------------------------------------

    private static class CustomerRow {
        final long id;
        final String name;
        final double due;
        CustomerRow(long id, String name, double due) {
            this.id = id; this.name = name; this.due = due;
        }
    }

    private static class AgingRow {
        final String bucket;
        final int count;
        final double totalDue;
        AgingRow(String bucket, int count, double totalDue) {
            this.bucket = bucket; this.count = count; this.totalDue = totalDue;
        }
    }
}
