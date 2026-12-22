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

/** 正在运行的应用列表适配器。 */
public final class ProcessListAdapter extends BaseAdapter {

    private final LayoutInflater inflater;
    private final List<ProcessInfo> items = new ArrayList<ProcessInfo>();
    private final SimpleDateFormat startFormat =
            new SimpleDateFormat("MM-dd HH:mm", Locale.US);

    public ProcessListAdapter(Context context) {
        this.inflater = LayoutInflater.from(context);
    }

    public void setData(List<ProcessInfo> data) {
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
    public ProcessInfo getItem(int position) {
        return items.get(position);
    }

    @Override
    public long getItemId(int position) {
        return items.get(position).pid;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        View v = convertView;
        if (v == null) {
            v = inflater.inflate(R.layout.item_process, parent, false);
        }
        ProcessInfo p = items.get(position);
        ((TextView) v.findViewById(R.id.proc_label)).setText(p.label);
        ((TextView) v.findViewById(R.id.proc_name)).setText(p.name);
        ((TextView) v.findViewById(R.id.proc_start)).setText(formatStart(p.startTimeMillis));
        ((TextView) v.findViewById(R.id.proc_pid)).setText(String.valueOf(p.pid));
        ((TextView) v.findViewById(R.id.proc_cpu)).setText(
                p.cpuPercent < 0 ? "—" : String.format(Locale.US, "%.1f%%", p.cpuPercent));
        ((TextView) v.findViewById(R.id.proc_mem)).setText(formatMem(p.pssKb));
        ((TextView) v.findViewById(R.id.proc_tx)).setText(formatBytes(p.txBytes));
        ((TextView) v.findViewById(R.id.proc_rx)).setText(formatBytes(p.rxBytes));
        return v;
    }

    private String formatStart(long millis) {
        if (millis <= 0) {
            return "—";
        }
        try {
            return startFormat.format(new Date(millis));
        } catch (Exception e) {
            return "—";
        }
    }

    private static String formatMem(long kb) {
        if (kb < 0) {
            return "—";
        }
        if (kb < 1024) {
            return kb + " KB";
        }
        if (kb < 1024L * 1024L) {
            return String.format(Locale.US, "%.0f MB", kb / 1024.0);
        }
        return String.format(Locale.US, "%.2f GB", kb / (1024.0 * 1024.0));
    }

    private static String formatBytes(long bytes) {
        if (bytes < 0) {
            return "—";
        }
        if (bytes == 0) {
            return "0 B";
        }
        if (bytes < 1024) {
            return bytes + " B";
        }
        double gb = bytes / 1073741824.0;
        if (gb >= 1.0) {
            return String.format(Locale.US, "%.2f GB", gb);
        }
        double mb = bytes / 1048576.0;
        if (mb >= 1.0) {
            return String.format(Locale.US, "%.1f MB", mb);
        }
        return String.format(Locale.US, "%.0f KB", bytes / 1024.0);
    }
}
