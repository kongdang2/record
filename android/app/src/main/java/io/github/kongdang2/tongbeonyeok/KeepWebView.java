package io.github.kongdang2.tongbeonyeok;

import android.content.Context;
import android.view.View;
import android.webkit.WebView;

/**
 * 녹음·정리 중에는 앱이 뒤로 가거나 화면이 꺼져도 웹 화면이 "보이는 중"이라고 알려 준다.
 * 그래야 크롬 엔진이 마이크·타이머·연결을 멈추거나 늦추지 않는다.
 */
public class KeepWebView extends WebView {
    private boolean keep = false;
    private int realVisibility = View.VISIBLE;

    public KeepWebView(Context ctx) { super(ctx); }

    public void setKeepAlive(boolean on) {
        if (keep == on) return;
        keep = on;
        // 끄는 순간 실제 상태(숨김일 수도 있다)를 다시 알려 준다
        super.onWindowVisibilityChanged(on ? View.VISIBLE : realVisibility);
    }

    public boolean isKeepAlive() { return keep; }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        realVisibility = visibility;
        super.onWindowVisibilityChanged(keep ? View.VISIBLE : visibility);
    }
}
