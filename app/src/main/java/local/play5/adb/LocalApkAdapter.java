package local.play5.adb;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** 本地安装 APK 列表适配器。 */
public final class LocalApkAdapter extends BaseAdapter {

    private final LayoutInflater inflater;
    private final SimpleDateFormat dateFormat =
            new SimpleDateFormat("MM-dd HH:mm", Locale.getDefault());
    private final List<LocalApkItem> items = new ArrayList<LocalApkItem>();

    public LocalApkAdapter(Context context) {
        inflater = LayoutInflater.from(context);
    }

    public void setData(List<LocalApkItem> data) {
        items.clear();
        if (data != null) {
            items.addAll(data);
        }
        notifyDataSetChanged();
    }

    @Override
    public int getCount() {
        return items.size();
    }

    @Override
    public LocalApkItem getItem(int position) {
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        ViewHolder h;
        if (convertView == null) {
            convertView = inflater.inflate(R.layout.item_local_apk, parent, false);
            h = new ViewHolder();
            h.name = (TextView) convertView.findViewById(R.id.local_apk_name);
            h.path = (TextView) convertView.findViewById(R.id.local_apk_path);
            h.meta = (TextView) convertView.findViewById(R.id.local_apk_meta);
            convertView.setTag(h);
        } else {
            h = (ViewHolder) convertView.getTag();
        }
        LocalApkItem item = items.get(position);
        h.name.setText(item.name);
        h.path.setText(item.path);
        String date = item.modifiedSeconds > 0
                ? dateFormat.format(new Date(item.modifiedSeconds * 1000L)) : "";
        String meta = fmtBytes(item.sizeBytes);
        if (!date.isEmpty()) {
            meta += " · " + date;
        }
        h.meta.setText(meta);
        return convertView;
    }

    private static String fmtBytes(long bytes) {
        if (bytes <= 0) {
            return "0 B";
        }
        if (bytes < 1024) {
            return bytes + " B";
        }
        double kb = bytes / 1024.0;
        if (kb < 1024) {
            return String.format(Locale.US, "%.1f KB", kb);
        }
        double mb = kb / 1024.0;
        if (mb < 1024) {
            return String.format(Locale.US, "%.1f MB", mb);
        }
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }

    private static final class ViewHolder {
        TextView name;
        TextView path;
        TextView meta;
    }
}
