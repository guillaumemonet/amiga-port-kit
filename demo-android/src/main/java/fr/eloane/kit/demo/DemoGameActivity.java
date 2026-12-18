package fr.eloane.kit.demo;

import android.app.Activity;
import android.os.Bundle;
import android.widget.ScrollView;
import android.widget.TextView;
import fr.eloane.kit.data.DiskSet;
import fr.eloane.kit.launcher.android.PortDisks;

/** Tient lieu de jeu : affiche les disquettes remises par le lanceur. */
public final class DemoGameActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        DiskSet disks = PortDisks.get(this);
        StringBuilder sb = new StringBuilder(PortDisks.config(this).game()).append("\n\n");
        for (DiskSet.Disk d : disks.disks()) {
            sb.append(d.id()).append(" : ").append(d.adf()).append('\n');
        }
        TextView t = new TextView(this);
        t.setPadding(48, 96, 48, 48);
        t.setTextColor(0xFFE8EEF4);
        t.setText(sb);
        ScrollView s = new ScrollView(this);
        s.addView(t);
        setContentView(s);
    }
}
