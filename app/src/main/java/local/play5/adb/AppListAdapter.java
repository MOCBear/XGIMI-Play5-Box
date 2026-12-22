package local.play5.adb;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** 已安装应用列表适配器。 */
public final class AppListAdapter extends BaseAdapter {

    private final Context context;
    private final LayoutInflater inflater;
    private final List<AppItem> items = new ArrayList<AppItem>();

    public AppListAdapter(Context context) {
        this.context = context.getApplicationContext();
        inflater = LayoutInflater.from(context);
    }

    public void setData(List<AppItem> data) {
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
    public AppItem getItem(int position) {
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
            convertView = inflater.inflate(R.layout.item_app, parent, false);
            h = new ViewHolder();
            h.icon = (ImageView) convertView.findViewById(R.id.app_icon);
            h.label = (TextView) convertView.findViewById(R.id.app_label);
            h.pkg = (TextView) convertView.findViewById(R.id.app_package);
            h.version = (TextView) convertView.findViewById(R.id.app_version);
            convertView.setTag(h);
        } else {
            h = (ViewHolder) convertView.getTag();
        }
        AppItem item = items.get(position);
        final ImageView icon = h.icon;
        final String pkg = item.packageName;
        icon.setTag(pkg);
        Bitmap cached = AppIconCache.getCached(pkg);
        if (cached != null) {
            icon.setImageBitmap(cached);
        } else {
            icon.setImageResource(android.R.drawable.sym_def_app_icon);
            AppIconCache.request(context, pkg, new AppIconCache.Callback() {
                @Override
                public void onIconLoaded(String packageName, Bitmap bitmap) {
                    if (!pkg.equals(icon.getTag())) {
                        return;
                    }
                    if (bitmap != null) {
                        icon.setImageBitmap(bitmap);
                    } else {
                        icon.setImageResource(android.R.drawable.sym_def_app_icon);
                    }
                }
            });
        }
        h.label.setText(item.label);
        h.pkg.setText(item.packageName);
        String ver = item.versionName.isEmpty() ? "" : "v" + item.versionName;
        if (item.systemApp) {
            h.version.setText(ver.isEmpty() ? "系统" : "系统 · " + ver);
        } else {
            h.version.setText(ver);
        }
        return convertView;
    }

    private static final class ViewHolder {
        ImageView icon;
        TextView label;
        TextView pkg;
        TextView version;
    }
}
