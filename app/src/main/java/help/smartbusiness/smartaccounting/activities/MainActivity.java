package help.smartbusiness.smartaccounting.activities;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ListView;
import android.widget.SimpleCursorAdapter;

import androidx.appcompat.widget.SearchView;
import androidx.appcompat.widget.Toolbar;
import androidx.cardview.widget.CardView;
import androidx.loader.app.LoaderManager;
import androidx.loader.content.CursorLoader;
import androidx.loader.content.Loader;

import com.getbase.floatingactionbutton.FloatingActionButton;
import com.getbase.floatingactionbutton.FloatingActionsMenu;
import com.google.android.material.snackbar.Snackbar;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;

import help.smartbusiness.smartaccounting.R;
import help.smartbusiness.smartaccounting.db.AccountingDbHelper;
import help.smartbusiness.smartaccounting.db.AccountingProvider;
import help.smartbusiness.smartaccounting.services.ExportDbService;
import help.smartbusiness.smartaccounting.services.ImportDbService;

public class MainActivity extends SmartAccountingActivity
        implements LoaderManager.LoaderCallbacks<Cursor>, AdapterView.OnItemClickListener {

    public static final String TAG = MainActivity.class.getCanonicalName();

    private static final String SORT_DUE = AccountingDbHelper.CDV_DUE + " DESC";
    private static final String SORT_ACTIVITY = AccountingDbHelper.CAV_LAST_ACTIVITY + " ASC";

    private ListView mListView;
    private CustomerDueAdapter mAdapter;
    private String mCurrentSort = SORT_DUE;
    private String mCurrentSearch = "";
    private boolean mSortByDue = true;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        logEvent("app_opened");
        setContentView(R.layout.activity_main);
        Toolbar toolbar = (Toolbar) findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        setUpFabs();
        mListView = (ListView) findViewById(R.id.customer_due_list);
        mAdapter = new CustomerDueAdapter(this, buildOverdueCutoff());
        mListView.setAdapter(mAdapter);
        mListView.setOnItemClickListener(this);
        restartLoader();
    }

    @Override
    protected void onResume() {
        super.onResume();
        mAdapter.setOverdueCutoffDate(buildOverdueCutoff());
    }

    private String buildOverdueCutoff() {
        SharedPreferences prefs = getSharedPreferences(ReportActivity.PREFS_NAME, MODE_PRIVATE);
        boolean enabled = prefs.getBoolean(ReportActivity.PREF_DAYS_ENABLED, true);
        if (!enabled) return "";
        int days = prefs.getInt(ReportActivity.PREF_DAYS_COUNT, ReportActivity.DEFAULT_DAYS);
        Calendar cal = Calendar.getInstance();
        cal.add(Calendar.DAY_OF_YEAR, -days);
        return new SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(cal.getTime());
    }

    private void restartLoader() {
        Bundle args = new Bundle();
        args.putString("sort", mCurrentSort);
        args.putString("search", mCurrentSearch);
        LoaderManager.getInstance(this).restartLoader(R.id.customer_loader, args, this);
    }

    private void setUpFabs() {
        final FloatingActionsMenu menu = (FloatingActionsMenu) findViewById(R.id.create_fab_menu);
        FloatingActionButton purchaseButton = (FloatingActionButton) findViewById(R.id.purchase_create_fab);
        FloatingActionButton creditButton = (FloatingActionButton) findViewById(R.id.credit_create_fab);
        purchaseButton.setOnClickListener(v -> {
            startActivity(new Intent(getApplicationContext(), CreatePurchase.class));
            menu.toggle();
        });
        creditButton.setOnClickListener(v -> {
            startActivity(new Intent(getApplicationContext(), CreateCreditActivity.class));
            menu.toggle();
        });
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_main, menu);
        SearchView searchView = (SearchView) menu.findItem(R.id.action_search).getActionView();
        searchView.setIconifiedByDefault(false);
        int maxWidthPx = (int) (160 * getResources().getDisplayMetrics().density);
        searchView.setMaxWidth(maxWidthPx);
        searchView.setQueryHint(getString(R.string.search_hint));
        searchView.setOnQueryTextListener(new SearchView.OnQueryTextListener() {
            @Override
            public boolean onQueryTextSubmit(String query) {
                return true;
            }

            @Override
            public boolean onQueryTextChange(String newText) {
                mCurrentSearch = newText == null ? "" : newText.trim();
                restartLoader();
                return true;
            }
        });
        searchView.setOnCloseListener(() -> {
            mCurrentSearch = "";
            restartLoader();
            return false;
        });
        updateSortMenuTitle(menu);
        return true;
    }

    private void updateSortMenuTitle(Menu menu) {
        MenuItem sortItem = menu.findItem(R.id.action_sort);
        if (sortItem != null) {
            sortItem.setTitle(mSortByDue ? R.string.action_sort_activity : R.string.action_sort_due);
        }
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();

        if (id == R.id.action_export) {
            if (AccountingDbHelper.dbEmpty(this)) {
                Snackbar.make(mListView, R.string.export_cancelled_message, Snackbar.LENGTH_LONG).show();
            } else {
                ExportDbService.startExport(this);
                Snackbar.make(mListView, R.string.export_start_message, Snackbar.LENGTH_LONG).show();
            }
            return true;

        } else if (id == R.id.action_import) {
            if (AccountingDbHelper.dbEmpty(this)) {
                ImportDbService.startImport(this);
                Snackbar.make(mListView, R.string.import_start_message, Snackbar.LENGTH_LONG).show();
            } else {
                Snackbar.make(mListView, R.string.import_cancelled_message, Snackbar.LENGTH_LONG).show();
            }
            return true;

        } else if (id == R.id.action_sort) {
            mSortByDue = !mSortByDue;
            mCurrentSort = mSortByDue ? SORT_DUE : SORT_ACTIVITY;
            invalidateOptionsMenu();
            restartLoader();
            return true;

        } else if (id == R.id.action_insights) {
            startActivity(new Intent(this, InsightsActivity.class));
            return true;

        } else if (id == R.id.action_reports) {
            startActivity(new Intent(this, ReportActivity.class));
            return true;

        } else if (id == R.id.action_logout) {
            Intent logoutIntent = new Intent(this, BackupActivity.class);
            logoutIntent.putExtra(BackupActivity.LOGOUT_REQUEST, true);
            startActivity(logoutIntent);
            finish();
        }

        return super.onOptionsItemSelected(item);
    }

    @Override
    public Loader<Cursor> onCreateLoader(int id, Bundle args) {
        String sort = args != null ? args.getString("sort", SORT_DUE) : SORT_DUE;
        String search = args != null ? args.getString("search", "") : "";

        String selection;
        String[] selectionArgs;
        String effectiveSort;
        if (TextUtils.isEmpty(search)) {
            selection = AccountingDbHelper.CDV_DUE + " <> 0";
            selectionArgs = null;
            effectiveSort = sort;
        } else {
            selection = AccountingDbHelper.CDV_DUE + " <> 0 AND "
                    + AccountingDbHelper.CUSTOMERS_COL_NAME + " LIKE ?";
            selectionArgs = new String[]{"%" + search + "%"};
            // While searching: names starting with query first, then rest alphabetically
            effectiveSort = "CASE WHEN " + AccountingDbHelper.CUSTOMERS_COL_NAME
                    + " LIKE '" + search.replace("'", "''") + "%' THEN 0 ELSE 1 END ASC, "
                    + AccountingDbHelper.CUSTOMERS_COL_NAME + " ASC";
        }

        return new CursorLoader(this,
                Uri.parse(AccountingProvider.CUSTOMER_ACTIVITY_CONTENT_URI),
                null, selection, selectionArgs, effectiveSort);
    }

    @Override
    public void onLoadFinished(Loader<Cursor> loader, Cursor data) {
        mAdapter.changeCursor(data);
    }

    @Override
    public void onLoaderReset(Loader<Cursor> loader) {
    }

    @Override
    public void onItemClick(AdapterView<?> adapterView, View view, int i, long l) {
        Cursor rowCursor = (Cursor) adapterView.getItemAtPosition(i);
        long customerId = rowCursor.getLong(rowCursor.getColumnIndex(AccountingDbHelper.ID));
        startActivity(new Intent(this, TransactionListActivity.class)
                .putExtra(TransactionListActivity.CUSTOMER_ID, customerId));
    }

    // -------------------------------------------------------------------------
    // Custom adapter with overdue card highlight
    // -------------------------------------------------------------------------

    private static class CustomerDueAdapter extends SimpleCursorAdapter {

        private String mOverdueCutoffDate;

        CustomerDueAdapter(Context context, String overdueCutoffDate) {
            super(context, R.layout.customer_due_list_layout, null,
                    new String[]{
                            AccountingDbHelper.CUSTOMERS_COL_NAME,
                            AccountingDbHelper.CDV_DUE,
                            AccountingDbHelper.CUSTOMERS_COL_ADDRESS},
                    new int[]{
                            R.id.due_customer_name,
                            R.id.customer_due_amount,
                            R.id.due_customer_address},
                    0);
            mOverdueCutoffDate = overdueCutoffDate;
        }

        void setOverdueCutoffDate(String date) {
            mOverdueCutoffDate = date;
            notifyDataSetChanged();
        }

        @Override
        public void bindView(View view, Context context, Cursor cursor) {
            super.bindView(view, context, cursor);
            if (!(view instanceof CardView)) return;
            CardView card = (CardView) view;

            int lastActIdx = cursor.getColumnIndex(AccountingDbHelper.CAV_LAST_ACTIVITY);
            int dueIdx = cursor.getColumnIndex(AccountingDbHelper.CDV_DUE);
            double due = dueIdx >= 0 ? cursor.getDouble(dueIdx) : 0;

            boolean overdue = false;
            if (due > 0 && !TextUtils.isEmpty(mOverdueCutoffDate) && lastActIdx >= 0) {
                String lastAct = cursor.getString(lastActIdx);
                overdue = TextUtils.isEmpty(lastAct) || lastAct.compareTo(mOverdueCutoffDate) < 0;
            }
            card.setCardBackgroundColor(overdue
                    ? Color.parseColor("#FFF3E0")
                    : Color.WHITE);
        }
    }
}
