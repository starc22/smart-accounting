package help.smartbusiness.smartaccounting.activities;

import android.content.DialogInterface;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Message;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.AdapterView;
import android.widget.ExpandableListView;
import android.widget.SimpleCursorTreeAdapter;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.loader.app.LoaderManager;
import androidx.loader.content.CursorLoader;
import androidx.loader.content.Loader;

import com.getbase.floatingactionbutton.FloatingActionButton;
import com.getbase.floatingactionbutton.FloatingActionsMenu;

import help.smartbusiness.smartaccounting.R;
import help.smartbusiness.smartaccounting.utils.CustomerNameSuggester;
import help.smartbusiness.smartaccounting.db.AccountingDbHelper;
import help.smartbusiness.smartaccounting.db.AccountingProvider;
import help.smartbusiness.smartaccounting.fragments.YesNoDialog;
import help.smartbusiness.smartaccounting.models.Credit;
import help.smartbusiness.smartaccounting.models.Customer;
import help.smartbusiness.smartaccounting.models.Purchase;
import help.smartbusiness.smartaccounting.models.Transaction;
import help.smartbusiness.smartaccounting.activities.helpers.FilterTransaction;

public class TransactionListActivity extends SmartAccountingActivity implements LoaderManager.LoaderCallbacks<Cursor>, AdapterView.OnItemLongClickListener {

    public static final String TAG = TransactionListActivity.class.getCanonicalName();
    public static final String CUSTOMER_ID = "id";
    public static final String FILTER_FROM_DATE = "filter_from_date";
    public static final String FILTER_TO_DATE = "filter_to_date";

    private TextView mTotalAmount;
    private ExpandableListView mListView;
    private SimpleCursorTreeAdapter mAdapter;
    private long mCustomerId;
    private String mCustomerName = "";
    private String filterFromDate, filterToDate;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_transaction_list);
        mCustomerId = getIntent().getLongExtra(CUSTOMER_ID, -1);
        filterFromDate = getIntent().getStringExtra(FILTER_FROM_DATE);
        filterToDate = getIntent().getStringExtra(FILTER_TO_DATE);
        if (mCustomerId == -1) {
            finish();
        } else {
            mTotalAmount = (TextView) findViewById(R.id.total_amount);
            mListView = (ExpandableListView) findViewById(R.id.transactions_list);
            mAdapter = getListViewAdapter();
            mListView.setAdapter(mAdapter);
            mListView.setOnItemLongClickListener(this);
            LoaderManager.getInstance(this).initLoader(R.id.transaction_loader, null, this);
            LoaderManager.getInstance(this).initLoader(R.id.total_amount_loader, null, mAmountLoaderCallback);
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        if (!isFiltered()) {
            getMenuInflater().inflate(R.menu.menu_customer_transactions, menu);
        }
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        int id = item.getItemId();
        switch (id) {
            case R.id.action_filter:
                FilterTransaction.showDialog(this, mCustomerId);
                break;
            case R.id.action_share_statement:
                shareStatement();
                break;
        }
        return super.onOptionsItemSelected(item);
    }

    private SimpleCursorTreeAdapter getListViewAdapter() {
        return new SimpleCursorTreeAdapter(this,
                null,
                R.layout.transaction_item_layout,
                new String[]{
                        AccountingDbHelper.ID,
                        AccountingDbHelper.PURCHASE_COL_DATE,
                        AccountingDbHelper.PURCHASE_COL_REMARKS,
                        AccountingDbHelper.CPV_AMOUNT,
                        AccountingDbHelper.PURCHASE_COL_TYPE},
                new int[]{
                        R.id.transaction_id,
                        R.id.transaction_date,
                        R.id.transaction_remarks,
                        R.id.transaction_amount,
                        R.id.transaction_type},
                R.layout.transaction_item_purchase_item_layout,
                new String[]{
                        AccountingDbHelper.PI_COL_NAME,
                        AccountingDbHelper.PI_COL_RATE,
                        AccountingDbHelper.PI_COL_QUANTITY,
                        AccountingDbHelper.PI_COL_AMOUNT},
                new int[]{
                        R.id.transaction_item_pi_name,
                        R.id.transaction_item_pi_rate,
                        R.id.transaction_item_pi_quantity,
                        R.id.transaction_item_pi_amount}) {
            @Override
            protected Cursor getChildrenCursor(Cursor cursor) {
                // TODO Do this asynchronously with LoaderManager.
                String type = cursor.getString(cursor.getColumnIndex(AccountingDbHelper.PURCHASE_COL_TYPE));
                if (type.equals(AccountingDbHelper.PURCHASE_TYPE_BUY) ||
                        type.equals(AccountingDbHelper.PURCHASE_TYPE_SELL)) {
                    Purchase purchase = Purchase.fromCursor(cursor);
                    return getContentResolver().query(Uri.parse(AccountingProvider.CUSTOMER_CONTENT_URI
                                    + "/" + AccountingProvider.PURCHASES_BASE_PATH
                                    + "/" + purchase.getId()
                                    + "/" + AccountingProvider.PURCHASE_ITEMS_BASE_PATH),
                            null, null, null, null);
                }
                return null;
            }
        };
    }

    @Override
    public Loader<Cursor> onCreateLoader(int id, Bundle args) {
        return new CursorLoader(this, Uri.parse(
                AccountingProvider.CUSTOMER_CONTENT_URI
                        + "/" + mCustomerId
                        + "/" + AccountingProvider.TRANSACTION_BASE_PATH),
                null,
                FilterTransaction.getFilterQuery(filterFromDate, filterToDate),
                FilterTransaction.getFilterArgs(filterFromDate, filterToDate),
                AccountingDbHelper.PURCHASE_COL_DATE + " DESC, " + AccountingDbHelper.PURCHASE_COL_CREATED_AT + " DESC ");
    }

    @Override
    public void onLoadFinished(Loader<Cursor> loader, Cursor data) {
        mAdapter.setGroupCursor(data);
    }

    @Override
    public void onLoaderReset(Loader<Cursor> loader) {

    }

    @Override
    public boolean onItemLongClick(AdapterView<?> adapterView, View view, int position, long l) {
        TransactionOptions options = new TransactionOptions(position);
        options.show();
        return true;
    }

    private LoaderManager.LoaderCallbacks<Cursor> mAmountLoaderCallback = new LoaderManager.LoaderCallbacks<Cursor>() {
        @Override
        public Loader<Cursor> onCreateLoader(int id, Bundle args) {
            return new CursorLoader(TransactionListActivity.this, Uri.parse(
                    AccountingProvider.CUSTOMER_CONTENT_URI
                            + "/" + mCustomerId),
                    null, null, null, null);
        }

        @Override
        public void onLoadFinished(Loader<Cursor> loader, Cursor data) {
            if (data != null && data.moveToNext()) {
                Customer customer = Customer.fromCursor(data);
                mCustomerName = customer.getName();
                setTitle(customer.getFirstName() + "'s account");
                if (isFiltered()) {
                    mTotalAmount.setVisibility(View.GONE);
                } else {
                    mTotalAmount.setText(String.valueOf(customer.getDue()));
                    setUpFabs(customer);
                    if (customer.getDue() == 0.0) {
                        ClearTransaction clear = new ClearTransaction(customer);
                        clear.init();
                    }
                }
            }
        }

        @Override
        public void onLoaderReset(Loader<Cursor> loader) {

        }
    };

    private boolean isFiltered() {
        return filterFromDate != null;
    }

    private void shareStatement() {
        new Thread(() -> {
            String sql = "SELECT amount, date, remarks, type"
                    + " FROM ("
                    + "  SELECT amount, date, remarks, type FROM calculated_purchases WHERE c_id = ?"
                    + "  UNION ALL"
                    + "  SELECT amount, date, remarks, type FROM credits WHERE c_id = ?"
                    + " )"
                    + " ORDER BY date DESC";
            AccountingDbHelper helper = new AccountingDbHelper(this,
                    AccountingDbHelper.DATABASE_NAME, null, AccountingDbHelper.DATABASE_VERSION);
            Cursor cursor = helper.getReadableDatabase().rawQuery(sql,
                    new String[]{String.valueOf(mCustomerId), String.valueOf(mCustomerId)});

            File dir = getExternalFilesDir("reports");
            if (dir == null) {
                runOnUiThread(() -> Toast.makeText(this, R.string.report_csv_error, Toast.LENGTH_LONG).show());
                cursor.close();
                helper.close();
                return;
            }
            dir.mkdirs();
            String ts = new SimpleDateFormat("yyyyMMdd_HHmm", Locale.getDefault()).format(new Date());
            String safeName = mCustomerName.replaceAll("[^a-zA-Z0-9]", "_");
            File file = new File(dir, "statement_" + safeName + "_" + ts + ".csv");

            try (Writer w = new OutputStreamWriter(new FileOutputStream(file), "UTF-8")) {
                w.write("﻿");
                w.write("\"Date\",\"Type\",\"Amount (Rs)\",\"Remarks\"\n");
                while (cursor.moveToNext()) {
                    String date = safe(cursor.getString(cursor.getColumnIndex("date")));
                    String type = safe(cursor.getString(cursor.getColumnIndex("type")));
                    double amount = cursor.getDouble(cursor.getColumnIndex("amount")) / 100.0;
                    String remarks = safe(cursor.getString(cursor.getColumnIndex("remarks")));
                    w.write(q(date) + "," + q(type) + ","
                            + String.format(Locale.getDefault(), "%.2f", amount) + ","
                            + q(remarks) + "\n");
                }
                double balance = queryBalance(helper) / 100.0;
                String today = new SimpleDateFormat("yyyy-MM-dd", Locale.US).format(new Date());
                int balanceNote = balance > 0 ? R.string.statement_to_be_paid_by_customer
                        : balance < 0 ? R.string.statement_to_be_paid_to_customer
                        : R.string.statement_settled;
                w.write("\n");
                w.write(q(today) + "," + q(getString(R.string.statement_closing_balance)) + ","
                        + String.format(Locale.getDefault(), "%.2f", Math.abs(balance)) + ","
                        + q(getString(balanceNote)) + "\n");
            } catch (Exception e) {
                Log.e(TAG, "Statement CSV error", e);
                runOnUiThread(() -> Toast.makeText(this, R.string.report_csv_error, Toast.LENGTH_LONG).show());
                cursor.close();
                helper.close();
                return;
            }
            cursor.close();
            helper.close();

            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", file);
            Intent intent = new Intent(Intent.ACTION_SEND);
            intent.setType("text/csv");
            intent.putExtra(Intent.EXTRA_STREAM, uri);
            intent.putExtra(Intent.EXTRA_SUBJECT, mCustomerName + " – Statement");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            runOnUiThread(() -> startActivity(Intent.createChooser(intent,
                    getString(R.string.action_share_statement))));
        }).start();
    }

    private static String q(String val) {
        if (val == null) val = "";
        return "\"" + val.replace("\"", "\"\"") + "\"";
    }

    private static String safe(String val) {
        return val == null ? "" : val;
    }

    /** The customer's current balance in paise: positive when the customer owes money. */
    private double queryBalance(AccountingDbHelper helper) {
        Cursor c = helper.getReadableDatabase().rawQuery(
                "SELECT " + AccountingDbHelper.CDV_DUE + " FROM " + AccountingDbHelper.CUSTOMER_DUE_VIEW
                        + " WHERE " + AccountingDbHelper.ID + " = ?",
                new String[]{String.valueOf(mCustomerId)});
        double due = c.moveToFirst() ? c.getDouble(0) : 0;
        c.close();
        return due;
    }

    private void setUpFabs(final Customer customer) {
        final Intent intent = new Intent();
        intent.putExtra(CustomerNameSuggester.CUSTOMER_ID, customer.getId());
        intent.putExtra(CustomerNameSuggester.CUSTOMER_NAME, customer.getName());
        intent.putExtra(CustomerNameSuggester.CUSTOMER_ADDRESS, customer.getAddress());
        intent.putExtra(CustomerNameSuggester.CUSTOMER_DUE, customer.getDue());

        final FloatingActionsMenu menu = (FloatingActionsMenu)
                findViewById(R.id.transaction_create_fab_menu);
        FloatingActionButton purchaseButton = (FloatingActionButton)
                menu.findViewById(R.id.transaction_purchase_create_fab);
        FloatingActionButton creditButton = (FloatingActionButton)
                menu.findViewById(R.id.transaction_credit_create_fab);
        FloatingActionButton editCustomerButton = (FloatingActionButton)
                menu.findViewById(R.id.transaction_credit_edit_customer);

        purchaseButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                intent.setClass(TransactionListActivity.this, CreatePurchase.class);
                startActivity(intent);
                menu.toggle();
            }
        });
        creditButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                intent.setClass(TransactionListActivity.this, CreateCreditActivity.class);
                startActivity(intent);
                menu.toggle();
            }
        });
        editCustomerButton.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View view) {
                intent.setClass(TransactionListActivity.this, EditCustomerActivity.class);
                startActivity(intent);
                menu.toggle();
            }
        });
        menu.setVisibility(View.VISIBLE);
    }

    private class ClearTransaction implements YesNoDialog.DialogClickListener, Handler.Callback {

        private Customer mCustomer;
        private Handler handler = new Handler(this);

        public ClearTransaction(Customer customer) {
            this.mCustomer = customer;
        }

        public void init() {
            handler.sendEmptyMessage(0);
        }

        @Override
        public boolean handleMessage(Message message) {
            if (message.what == 0) {
                showDialog();
            }
            return false;
        }

        public void showDialog() {
            YesNoDialog dialog = YesNoDialog
                    .newInstance("", getString(R.string.transaction_delete_message));
            dialog.setCallback(this);
            dialog.show(getSupportFragmentManager(), YesNoDialog.TAG);
        }


        @Override
        public void onYesClick() {
            YesNoDialog dialog = YesNoDialog.newInstance(
                    getString(R.string.transaction_delete_confirm),
                    getString(R.string.transaction_delete_confirm_message));
            dialog.setCallback(new YesNoDialog.DialogClickListener() {
                @Override
                public void onYesClick() {
                    mCustomer.delete(TransactionListActivity.this);
                    mTotalAmount.setText(null);
                }

                @Override
                public void onNoClick() {

                }
            });
            dialog.show(getSupportFragmentManager(), YesNoDialog.TAG);
        }

        @Override
        public void onNoClick() {

        }

    }

    private class TransactionOptions implements DialogInterface.OnClickListener, YesNoDialog.DialogClickListener {

        private Transaction mTransaction;

        public TransactionOptions(int flatAdapterPosition) {
            int groupPosition = getGroupPosition(flatAdapterPosition);
            Cursor transactionCursor = mAdapter.getGroup(groupPosition);
            this.mTransaction = Transaction.fromCursor(transactionCursor);
        }

        private int getGroupPosition(int flatPos) {
            long packedPos = mListView.getExpandableListPosition(flatPos);
            return ExpandableListView.getPackedPositionGroup(packedPos);
        }

        public void show() {
            CharSequence[] options = new CharSequence[]{"Edit", "Delete"};
            AlertDialog.Builder builder = new AlertDialog.Builder(TransactionListActivity.this);
            builder.setItems(options, this).show();
        }

        /**
         * Options dialog on click.
         *
         * @param dialogInterface Dialog.
         * @param i               Clicked position.
         */
        public void onClick(DialogInterface dialogInterface, int i) {
            switch (i) {
                case 0:
                    startEditActivity();
                    break;
                case 1:
                    YesNoDialog dialog = YesNoDialog.newInstance("", "Confirm delete?");
                    dialog.setCallback(this);
                    dialog.show(getSupportFragmentManager(), YesNoDialog.TAG);
                    break;
            }
        }

        /**
         * On delete confirmed.
         */
        @Override
        public void onYesClick() {
            deleteTransaction();
        }

        /**
         * On delete cancelled.
         */
        @Override
        public void onNoClick() {
        }

        private void startEditActivity() {
            Intent editIntent = null;
            if (mTransaction.getTransactionType().equals(Purchase.class)) {
                editIntent = new Intent(TransactionListActivity.this, EditPurchaseActivity.class);
                editIntent.putExtra(EditPurchaseActivity.PURCHASE_ID, mTransaction.getId());
            } else if (mTransaction.getTransactionType().equals(Credit.class)) {
                editIntent = new Intent(TransactionListActivity.this, EditCreditActivity.class);
                editIntent.putExtra(EditCreditActivity.CREDIT_ID, mTransaction.getId());
            }
            startActivity(editIntent);
        }

        private void deleteTransaction() {
            mTransaction.delete(TransactionListActivity.this);
        }

    }
}