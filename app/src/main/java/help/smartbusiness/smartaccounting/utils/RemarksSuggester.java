package help.smartbusiness.smartaccounting.utils;

import android.content.Context;
import android.widget.ArrayAdapter;

import com.rengwuxian.materialedittext.MaterialAutoCompleteTextView;

import java.util.ArrayList;
import java.util.List;

import help.smartbusiness.smartaccounting.db.AccountingDbHelper;

import android.database.Cursor;

/**
 * Populates a MaterialAutoCompleteTextView with the most-used remarks
 * across all purchases and credits (union, grouped by count desc, top 5).
 */
public class RemarksSuggester {

    private static final int MAX_SUGGESTIONS = 5;

    private RemarksSuggester() {}

    public static void initSuggestions(Context context, MaterialAutoCompleteTextView textView) {
        new Thread(() -> {
            List<String> remarks = loadTopRemarks(context);
            textView.post(() -> {
                ArrayAdapter<String> adapter = new ArrayAdapter<>(
                        context,
                        android.R.layout.simple_dropdown_item_1line,
                        remarks);
                textView.setAdapter(adapter);
                textView.setThreshold(1);
            });
        }).start();
    }

    private static List<String> loadTopRemarks(Context context) {
        List<String> list = new ArrayList<>();
        String sql = "SELECT remarks"
                + " FROM ("
                + "  SELECT remarks FROM " + AccountingDbHelper.TABLE_PURCHASE
                + "  WHERE remarks IS NOT NULL AND remarks != ''"
                + "  UNION ALL"
                + "  SELECT remarks FROM " + AccountingDbHelper.TABLE_CREDIT
                + "  WHERE remarks IS NOT NULL AND remarks != ''"
                + " )"
                + " GROUP BY remarks"
                + " ORDER BY COUNT(*) DESC"
                + " LIMIT " + MAX_SUGGESTIONS;
        AccountingDbHelper helper = new AccountingDbHelper(
                context, AccountingDbHelper.DATABASE_NAME, null, AccountingDbHelper.DATABASE_VERSION);
        Cursor c = helper.getReadableDatabase().rawQuery(sql, null);
        while (c.moveToNext()) {
            list.add(c.getString(0));
        }
        c.close();
        helper.close();
        return list;
    }
}
