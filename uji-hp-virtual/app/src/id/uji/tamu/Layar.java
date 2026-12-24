package id.uji.tamu;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.util.Log;
import android.view.Display;
import android.view.MotionEvent;
import android.widget.TextView;

public class Layar extends Activity {
    boolean aman() { return false; }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (aman()) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        TextView t = new TextView(this);
        t.setBackgroundColor(aman() ? Color.RED : Color.GREEN);
        t.setTextSize(40);
        t.setText(aman() ? "TERLINDUNGI" : "BIASA");
        setContentView(t);
        Display d = getDisplay();
        Log.i("TAMU", (aman() ? "aman" : "biasa") + " layar=" + d.getDisplayId()
            + " layarAman=" + ((d.getFlags() & Display.FLAG_SECURE) != 0) + " uid=" + android.os.Process.myUid());
    }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == 0) Log.i("TAMU", "sentuh " + e.getX() + "," + e.getY() + " layar=" + getDisplay().getDisplayId());
        return super.dispatchTouchEvent(e);
    }
}
