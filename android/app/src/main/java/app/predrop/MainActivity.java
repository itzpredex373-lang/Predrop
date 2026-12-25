package app.predrop;

import android.app.Activity;
import android.os.Bundle;
import android.graphics.Color;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity {
    private final int background = Color.rgb(11, 18, 32);
    private final int panel = Color.rgb(17, 28, 45);
    private final int accent = Color.rgb(116, 224, 189);
    private TextView status;

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private Button button(String label) {
        Button view = new Button(this);
        view.setText(label);
        view.setAllCaps(false);
        view.setTextColor(Color.rgb(9, 32, 25));
        view.setBackgroundTintList(android.content.res.ColorStateList.valueOf(accent));
        return view;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(background);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(24, 32, 24, 24);
        scroll.addView(root);

        TextView brand = text("◈  Predrop", 20, Color.WHITE, true);
        root.addView(brand);

        TextView title = text("Send files.\nSimply.", 42, Color.WHITE, true);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(-1, -2);
        titleParams.topMargin = 44;
        root.addView(title, titleParams);

        TextView subtitle = text("Direct sharing between your devices. No cloud. No account.", 14, 0xFF91A1B7, false);
        LinearLayout.LayoutParams subParams = new LinearLayout.LayoutParams(-1, -2);
        subParams.topMargin = 12;
        root.addView(subtitle, subParams);

        LinearLayout devicePanel = new LinearLayout(this);
        devicePanel.setOrientation(LinearLayout.VERTICAL);
        devicePanel.setPadding(18, 18, 18, 18);
        devicePanel.setBackgroundTintList(android.content.res.ColorStateList.valueOf(panel));
        devicePanel.setBackground(getDrawable(android.R.drawable.dialog_holo_dark_frame));
        LinearLayout.LayoutParams panelParams = new LinearLayout.LayoutParams(-1, -2);
        panelParams.topMargin = 32;
        root.addView(devicePanel, panelParams);

        devicePanel.addView(text("Nearby devices", 18, Color.WHITE, true));
        status = text("Device discovery is not connected yet.", 12, 0xFF91A1B7, false);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(-1, -2);
        statusParams.topMargin = 8;
        devicePanel.addView(status, statusParams);

        Button refresh = button("Refresh devices");
        LinearLayout.LayoutParams refreshParams = new LinearLayout.LayoutParams(-1, -2);
        refreshParams.topMargin = 18;
        devicePanel.addView(refresh, refreshParams);
        refresh.setOnClickListener(v -> status.setText("Discovery engine is coming in the next build."));

        Button choose = button("Choose files");
        LinearLayout.LayoutParams chooseParams = new LinearLayout.LayoutParams(-1, -2);
        chooseParams.topMargin = 22;
        root.addView(choose, chooseParams);
        choose.setOnClickListener(v -> {
            android.content.Intent intent = new android.content.Intent(android.content.Intent.ACTION_GET_CONTENT);
            intent.setType("*/*");
            intent.putExtra(android.content.Intent.EXTRA_ALLOW_MULTIPLE, true);
            startActivityForResult(android.content.Intent.createChooser(intent, "Choose files"), 100);
        });

        TextView footer = text("Predrop  •  Local network sharing", 12, 0xFF91A1B7, false);
        footer.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams footerParams = new LinearLayout.LayoutParams(-1, -2);
        footerParams.topMargin = 36;
        root.addView(footer, footerParams);

        setContentView(scroll);
    }
}
