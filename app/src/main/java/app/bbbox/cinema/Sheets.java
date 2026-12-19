package app.bbbox.cinema;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.SystemClock;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Display;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

import androidx.media3.common.C;

import java.util.List;
import java.util.function.IntConsumer;
import java.util.function.Supplier;

import static app.bbbox.cinema.Art.*;

/** All permissions, login and fine adjustments take place on the phone. */
final class Sheets {
    private final MainActivity app;
    private final Projection p;
    private final float d;
    private long closeAfter;
    private Dialog current;
    private LinearLayout column;

    Sheets(MainActivity app) {
        this.app = app;
        p = app.projection;
        d = app.getResources().getDisplayMetrics().density;
    }

    boolean visible() { return current != null && current.isShowing(); }
    void dismiss() {
        if (current == null) return;
        Dialog closing = current;
        Window w = closing.getWindow();
        if (w != null && (w.getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE) != 0
                && closing.getCurrentFocus() instanceof EditText) hideKeyboard();
        long delay = closeAfter - SystemClock.uptimeMillis();
        if (delay > 0 && !app.isFinishing() && !app.isDestroyed()) {
            // Dismissing a secure IME target in the middle of its hide animation can
            // leave *both* displays protected on Android 16. Keep the token valid.
            closing.setCancelable(false);
            closing.getWindow().addFlags(WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE);
            closing.getWindow().getDecorView().postDelayed(closing::dismiss, delay);
        } else closing.dismiss();
        current = null;
        column = null;
        closed(closing);
    }

    private void hideKeyboard() {
        // Hide the password IME while its secure window token is still valid.
        closeAfter = SystemClock.uptimeMillis() + 480;
        InputMethodManager input = app.getSystemService(InputMethodManager.class);
        if (input != null) input.hideSoftInputFromWindow(column.getWindowToken(), 0);
        column.setFocusableInTouchMode(true);
        column.requestFocus();
    }
    private int dp(float n) { return Math.round(n*d); }

    private GradientDrawable surface(int color, int radius, int edge) {
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(color);
        bg.setCornerRadius(dp(radius));
        if (edge != 0) bg.setStroke(Math.max(1,dp(.8f)),edge);
        return bg;
    }

    private GradientDrawable wash(int top, int bottom, int radius, int edge) {
        GradientDrawable bg = surface(top,radius,edge);
        bg.setOrientation(GradientDrawable.Orientation.TL_BR);
        bg.setColors(new int[]{top,bottom});
        return bg;
    }

    private TextView text(String content, int size, int color, Typeface face) {
        TextView v = new TextView(app);
        v.setText(content);
        v.setTextSize(size);
        v.setTextColor(color);
        v.setTypeface(face);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setLineSpacing(0,1.12f);
        return v;
    }

    private void add(View v, int height, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1,height > 0 ? dp(height) : -2);
        params.topMargin=dp(top);
        column.addView(v,params);
    }

    private void begin(String title) {
        dismiss();
        closeAfter = 0;
        current = new Dialog(app,android.R.style.Theme_Material_Dialog_NoActionBar);
        current.setOnDismissListener(dialog -> {
            if (current == dialog) { current = null; column = null; closed((Dialog)dialog); }
        });
        current.requestWindowFeature(Window.FEATURE_NO_TITLE);
        current.setCanceledOnTouchOutside(true);
        ScrollView scroll = new ScrollView(app) {
            @Override protected void onMeasure(int w, int h) {
                int max = (int)(getResources().getDisplayMetrics().heightPixels*.82f);
                if (MeasureSpec.getMode(h)!=MeasureSpec.UNSPECIFIED) max=Math.min(max,MeasureSpec.getSize(h));
                super.onMeasure(w,MeasureSpec.makeMeasureSpec(max,MeasureSpec.AT_MOST));
            }
        };
        scroll.setBackground(wash(0xff132a4b,0xff0a152d,28,0x5697cfff));
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setClipToOutline(true);
        column = new LinearLayout(app);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(21),dp(16),dp(21),dp(24));
        scroll.addView(column,new FrameLayout.LayoutParams(-1,-2));
        LinearLayout head = new LinearLayout(app);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(text(title,22,WHITE,HEAVY),new LinearLayout.LayoutParams(0,-2,1));
        TextView close = text("×",26,MUTED,NORMAL);
        close.setBackground(new RippleDrawable(ColorStateList.valueOf(0x337fe8ff),
                surface(0x15b8d7ff,24,LINE),null));
        close.setContentDescription("关闭");
        close.setGravity(Gravity.CENTER);
        close.setOnClickListener(v -> dismiss());
        head.addView(close,dp(42),dp(42));
        add(head,46,0);
        current.setContentView(scroll);
        Window w = current.getWindow();
        if (w != null) {
            w.setBackgroundDrawableResource(android.R.color.transparent);
            w.setDimAmount(.60f);
            if (app.getResources().getConfiguration().screenWidthDp < 600) {
                w.setGravity(Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
                WindowManager.LayoutParams position=w.getAttributes();
                position.y=dp(14);
                w.setAttributes(position);
            } else w.setGravity(Gravity.CENTER);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
    }

    private void show() {
        current.show();
        app.updateDiscovery();
        Window w = current.getWindow();
        if (w != null) {
            int width = app.remote.getWidth();
            if (width == 0) width=app.getResources().getDisplayMetrics().widthPixels;
            w.setLayout(Math.min(dp(510),width-dp(28)),ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    private TextView note(String value) {
        TextView v = text(value,14,MUTED,NORMAL);
        v.setLineSpacing(dp(3),1);
        add(v,0,8);
        return v;
    }

    private void label(String title) {
        add(text(title,15,WHITE,MEDIUM),0,18);
    }

    private TextView button(String title, boolean primary, Runnable click) {
        TextView v = text(title,16,primary ? INK : WHITE,MEDIUM);
        v.setGravity(Gravity.CENTER);
        v.setMaxLines(2);
        v.setEllipsize(TextUtils.TruncateAt.END);
        v.setPadding(dp(10),dp(5),dp(10),dp(5));
        v.setBackground(new RippleDrawable(ColorStateList.valueOf(0x38ffffff),
                primary ? wash(0xffbbf9ff,0xff64dbff,26,0)
                        : surface(0x244f8fdf,18,LINE),null));
        v.setOnClickListener(view -> click.run());
        add(v,52,11);
        return v;
    }

    private void link(String title, Runnable click) {
        button(title,false,() -> { dismiss(); click.run(); });
    }

    private void primary(String title, Runnable click) {
        button(title,true,() -> { dismiss(); click.run(); });
    }

    private EditText field(String hint, int type) {
        EditText v = new EditText(app);
        v.setSingleLine(true);
        v.setTextSize(16);
        v.setTextColor(WHITE);
        v.setHintTextColor(0xff97adcc);
        v.setInputType(type);
        v.setHint(hint);
        v.setContentDescription(hint);
        v.setBackground(surface(0xff09152a,16,LINE));
        v.setPadding(dp(14),0,dp(14),0);
        v.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        add(v,52,10);
        return v;
    }

    private CheckBox toggle(String title, boolean value) {
        CheckBox box = new CheckBox(app);
        box.setText(title);
        box.setTextColor(WHITE);
        box.setTextSize(15);
        box.setChecked(value);
        box.setButtonTintList(ColorStateList.valueOf(MINT));
        add(box,46,6);
        return box;
    }

    private void choices(String[] values, int selected, IntConsumer picked) {
        LinearLayout group = new LinearLayout(app);
        TextView[] views = new TextView[values.length];
        IntConsumer mark = which -> {
            for (int i=0;i<views.length;i++) {
                boolean chosen = i==which;
                views[i].setBackground(surface(chosen ? 0xff163f65 : 0xff142745,15,chosen ? MINT : LINE));
                views[i].setTextColor(chosen ? MINT : WHITE);
                views[i].setSelected(chosen);
            }
        };
        for (int i=0;i<values.length;i++) {
            int index=i;
            TextView v=views[i]=text(values[i],14,WHITE,MEDIUM);
            v.setGravity(Gravity.CENTER);
            v.setOnClickListener(view -> { mark.accept(index); picked.accept(index); });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0,dp(46),1);
            if (i>0) params.leftMargin=dp(7);
            group.addView(v,params);
        }
        mark.accept(selected);
        add(group,46,9);
    }

    private void range(String caption, int max, int value, IntConsumer changed, Supplier<String> display) {
        TextView title = text(caption+"     "+display.get(),16,WHITE,MEDIUM);
        add(title,0,16);
        LinearLayout row = new LinearLayout(app);
        row.setGravity(Gravity.CENTER_VERTICAL);
        SeekBar bar = new SeekBar(app);
        bar.setContentDescription(caption);
        bar.setMax(max);
        bar.setProgress(value);
        bar.setProgressTintList(ColorStateList.valueOf(MINT));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(0xff385170));
        bar.setThumbTintList(ColorStateList.valueOf(MINT));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b,int n,boolean user) {
                changed.accept(n);
                title.setText(app.getString(R.string.slider_value,caption,display.get()));
                app.pictureChanged();
            }
            @Override public void onStartTrackingTouch(SeekBar b) { }
            @Override public void onStopTrackingTouch(SeekBar b) { }
        });
        TextView left=text("−",25,WHITE,MEDIUM), right=text("+",24,WHITE,MEDIUM);
        left.setContentDescription("减小"+caption);
        right.setContentDescription("增大"+caption);
        for(TextView v:new TextView[]{left,right}) {
            v.setGravity(Gravity.CENTER);
            v.setBackground(surface(0xff1f385d,22,LINE));
        }
        left.setOnClickListener(v -> bar.setProgress(Math.max(0,bar.getProgress()-1)));
        right.setOnClickListener(v -> bar.setProgress(Math.min(max,bar.getProgress()+1)));
        row.addView(left,dp(43),dp(43));
        row.addView(bar,new LinearLayout.LayoutParams(0,dp(48),1));
        row.addView(right,dp(43),dp(43));
        add(row,48,5);
    }

    void connection() {
        begin("显示设备");
        Display active=app.route.active();
        if (active == null) {
            note(app.route.issue.isEmpty() ? "目前使用手机预览。用支持视频输出的 USB-C 线直连眼镜。" : app.route.issue);
        } else {
            note(active.getName()+"   ·   "+app.route.stage.getWidth()+" × "+app.route.stage.getHeight()
                    +"   ·   "+(app.dual()?"左右双屏":"单画面"));
        }
        if (app.route.selection()==Display.DEFAULT_DISPLAY) note("已选择仅用手机，可重新开启自动连接。");
        primary("自动检测外屏",() -> app.route.select(-1));
        for (Display display : app.route.displays())
            link("使用  "+display.getName(),() -> app.route.select(display.getDisplayId()));
        link("仅用手机预览",() -> app.route.select(Display.DEFAULT_DISPLAY));
        if (!app.route.external()) link("放大预览",() -> app.remote.expand(true));
        link("连接与手势说明",this::help);
        show();
    }

    void help() {
        begin("使用说明");
        label("连接雷鸟 GT");
        note("先在手机上启动 " + app.getString(R.string.app_name) + "，再用支持视频输出的 USB-C 线连接眼镜。若出现 DeX 桌面，可切回屏幕镜像，再点“自动检测外屏”。");
        label("播放 3D");
        note("选择对应的左右片源格式，并在眼镜菜单里打开 3D。雷鸟 GT 可同时按空间模式键和音量键切换。切回 2D 时，若仍看到两幅画面，请点手机的「切到 2D」。");
        label("控制与环视");
        note("单指移动指针，轻触确认，长按返回，双指上下滚动。播放时点空白处隐藏菜单。全景模式下直接滑动环视，双指捏合缩放，点准星回正。");
        label("校准与音轨");
        note("在“画面设置”里调模拟瞳距。播放时轻触手机上的片名可切换音轨、内嵌文字字幕和倍速。月亮按钮能调暗手机屏幕。");
        primary("知道了",() -> {});
        show();
    }

    void local() {
        begin("本地视频");
        note("只访问你选择的文件和文件夹。");
        primary("打开视频",() -> app.pick(false));
        link("添加文件夹",() -> app.pick(true));
        List<Library.Source> sources = app.library.sources(false);
        if (!sources.isEmpty()) {
            label("已授权文件夹");
            for (Library.Source s : sources) sourceButton(s);
            link("管理本地文件夹",() -> app.visit(Browser.Section.LOCAL));
        }
        if (!app.library.history.isEmpty()) link("最近播放",() -> app.visit(Browser.Section.HISTORY));
        show();
    }

    private void sourceButton(Library.Source source) {
        link(source.label(),() -> app.browser.openSource(source));
    }

    private Dialog lan;
    private LinearLayout found;
    private TextView state;
    private ProgressBar spinner;

    boolean networkVisible() { return current!=null && current==lan && current.isShowing(); }

    private void closed(Dialog sheet) {
        app.refresh();
        if (sheet==lan) {
            lan=null;
            found=null;
            state=null;
            spinner=null;
        }
        app.updateDiscovery();
    }

    private LinearLayout group() {
        LinearLayout layout=new LinearLayout(app);
        layout.setOrientation(LinearLayout.VERTICAL);
        add(layout,0,0);
        return layout;
    }

    void network() {
        begin("局域网共享");
        lan=current;
        LinearLayout header=new LinearLayout(app);
        header.setGravity(Gravity.CENTER_VERTICAL);
        spinner=new ProgressBar(app,null,android.R.attr.progressBarStyleSmall);
        spinner.setIndeterminateTintList(ColorStateList.valueOf(MINT));
        header.addView(spinner,dp(21),dp(21));
        state=text("",14,MUTED,MEDIUM);
        state.setPadding(dp(7),0,dp(6),0);
        state.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        header.addView(state,new LinearLayout.LayoutParams(0,-2,1));
        TextView refresh=text("重新扫描",14,MINT,MEDIUM);
        refresh.setGravity(Gravity.CENTER);
        refresh.setBackground(new RippleDrawable(ColorStateList.valueOf(0x307fe8ff),
                surface(0xff15375e,22,0x6682d8ff),null));
        refresh.setOnClickListener(v -> app.discovery.restart());
        header.addView(refresh,dp(82),dp(44));
        add(header,54,8);
        found=group();
        List<Library.Source> saved=app.library.sources(true);
        if (!saved.isEmpty()) {
            label("已保存的共享");
            for (Library.Source source : saved) sourceButton(source);
            link("管理共享",() -> app.visit(Browser.Section.LAN));
        }
        link("手动添加 SMB 共享",this::server);
        note("找不到设备？请确认已连入同一局域网，电脑或 NAS 已开启网络发现及 SMB 共享。");
        show();
        devicesChanged();
    }

    void devicesChanged() {
        if (!networkVisible()) return;
        SmbDiscovery discovery=app.discovery;
        state.setText(discovery.status());
        spinner.setVisibility(discovery.running()?View.VISIBLE:View.GONE);
        found.removeAllViews();
        for (SmbDevice device:discovery.devices()) {
            LinearLayout row=new LinearLayout(app);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(15),dp(12),dp(13),dp(12));
            row.setBackground(new RippleDrawable(ColorStateList.valueOf(0x307fe8ff),
                    surface(0xff162e52,18,0x5897cfff),null));
            LinearLayout lines=new LinearLayout(app);
            lines.setOrientation(LinearLayout.VERTICAL);
            TextView title=text(device.name(),17,WHITE,MEDIUM);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            lines.addView(title,-1,-2);
            TextView info=text(device.detail(),13,MUTED,NORMAL);
            info.setPadding(0,dp(3),0,0);
            lines.addView(info,-1,-2);
            row.addView(lines,new LinearLayout.LayoutParams(0,-2,1));
            TextView arrow=text("连接",14,MINT,MEDIUM);
            arrow.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
            row.addView(arrow,dp(46),dp(44));
            row.setContentDescription("连接 "+device.name()+" "+device.authority());
            row.setOnClickListener(v -> device(device));
            LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
            params.topMargin=dp(10);
            found.addView(row,params);
        }
    }

    void server() { new Login(null).present(); }

    void device(SmbDevice device) {
        if (app.route.external()) app.notifyUser("请在手机上确认设备并登录");
        new Login(device).present();
    }

    /** A scan hands off a numeric address only. No SMB authentication before confirmation.
     * Both ways of adding a share verify read access before creating a bookmark. */
    private final class Login {
        final SmbDevice target;
        Dialog sheet;
        LinearLayout form, options;
        EditText address, alias, user, password;
        CheckBox guest, remember, specify;
        TextView hint, submit, listHint;
        boolean busy;

        Login(SmbDevice target) { this.target=target; }

        void present() {
            begin(target==null ? "手动添加 SMB 共享" : "连接 SMB 设备");
            sheet=current;
            sheet.setCanceledOnTouchOutside(false);
            sheet.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
            if (target==null) {
                note("输入主机和共享名，例如 192.168.1.10/Movies。也支持端口和子目录。");
            } else {
                TextView server=note(target.name()+"\n"+target.detail());
                server.setTextColor(MINT);
                if (target.kind()==SmbDevice.Kind.COMPUTER) note("网络发现的电脑可能尚未开启 SMB，请确认是你的设备。");
            }
            LinearLayout main=column;
            form=group();
            column=form;
            int plain=InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
            if (target==null) {
                address=field("主机或 IP / 共享名",plain|InputType.TYPE_TEXT_VARIATION_URI);
                alias=field("显示名称（可选）",plain);
            }
            user=field("用户名或 域名\\用户名",plain);
            password=field("密码",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
            guest=toggle("匿名访问（访客）",false);
            remember=toggle("在此设备上加密保存密码",false);
            guest.setOnCheckedChangeListener((v,checked) -> updateFields());
            if (target!=null) {
                specify=toggle("指定共享名或子目录",false);
                address=field("共享名，例如 Movies",plain);
                address.setVisibility(View.GONE);
                specify.setOnCheckedChangeListener((v,on) -> {
                    address.setVisibility(on?View.VISIBLE:View.GONE);
                    submit.setText(action());
                });
            }
            hint=note(target==null ? "连接成功后保存地址。密码默认只在本次使用期间保留。"
                    : "确认设备后登录，选择要打开的共享文件夹。仅保存你选中的共享。");
            submit=button(action(),true,this::connect);
            if (target!=null) link("返回设备列表",Sheets.this::network);
            column=main;
            options=group();
            options.setVisibility(View.GONE);
            show();
        }

        private String action() {
            if (target==null || specify.isChecked()) return "连接并打开";
            return guest.isChecked() ? "查看共享文件夹" : "登录并查看共享";
        }

        private void updateFields() {
            boolean allow=!guest.isChecked();
            user.setEnabled(!busy && allow);
            password.setEnabled(!busy && allow);
            user.setAlpha(allow?1f:.4f);
            password.setAlpha(allow?1f:.4f);
            remember.setEnabled(!busy && allow);
            guest.setEnabled(!busy);
            address.setEnabled(!busy);
            if (alias!=null) alias.setEnabled(!busy);
            if (specify!=null) specify.setEnabled(!busy);
            submit.setEnabled(!busy);
            submit.setText(busy ? "正在连接…" : action());
        }

        private boolean alive() { return current==sheet && sheet.isShowing(); }

        private void connect() {
            if (busy || !alive()) return;
            String login=guest.isChecked() ? "" : user.getText().toString().trim();
            String pass=guest.isChecked() ? "" : password.getText().toString();
            boolean save=!guest.isChecked() && remember.isChecked();
            if (!guest.isChecked() && (login.isEmpty() || login.endsWith("\\"))) {
                user.setError("请输入用户名，或勾选匿名访问");
                return;
            }
            if (target==null || specify.isChecked()) {
                try {
                    String value=address.getText().toString();
                    ShareAddress endpoint=target==null ? ShareAddress.parse(value) : target.path(value);
                    openFolder(endpoint,login,pass,save);
                } catch (IllegalArgumentException e) {
                    address.setError(target==null ? e.getMessage() : "请填写共享名，例如 Movies");
                }
                return;
            }
            hideKeyboard();
            busy=true;
            updateFields();
            hint.setTextColor(MUTED);
            hint.setText("正在读取共享文件夹…");
            app.workers.execute(() -> {
                try {
                    List<String> names=SmbShare.folders(target,login,pass);
                    app.deliver(() -> {
                        if (!alive()) return;
                        busy=false;
                        updateFields();
                        if (names.isEmpty()) {
                            fallback("没有可列出的文件夹，可直接填写共享名。");
                        } else choose(names,login,pass,save);
                    });
                } catch (Exception | LinkageError e) {
                    app.deliver(() -> {
                        if (!alive()) return;
                        busy=false;
                        updateFields();
                        if (SmbShare.loginRejected(e)) {
                            hint.setTextColor(SAND);
                            hint.setText(loginError(e));
                        } else fallback("无法列出共享。"+SmbShare.message(e)+" 也可直接指定共享名。");
                    });
                }
            });
        }

        private String loginError(Throwable error) {
            if (guest.isChecked() && SmbShare.loginRejected(error))
                return "服务器未接受访客登录，请取消匿名访问并使用有读取权限的账号。";
            return SmbShare.message(error);
        }

        private void fallback(String message) {
            hint.setTextColor(SAND);
            hint.setText(message);
            specify.setChecked(true);
        }

        private void choose(List<String> names,String login,String pass,boolean save) {
            form.setVisibility(View.GONE);
            options.removeAllViews();
            options.setVisibility(View.VISIBLE);
            LinearLayout main=column;
            column=options;
            label("选择共享文件夹");
            listHint=note("共 "+names.size()+" 个共享，打开后加入已保存的共享。");
            for (String name:names) {
                button(name,false,() -> openFolder(target.folder(name),login,pass,save));
            }
            button("更换账号或指定共享名",false,() -> {
                if (busy) return;
                options.setVisibility(View.GONE);
                options.removeAllViews();
                form.setVisibility(View.VISIBLE);
                hint.setText("确认账号后再连接，或直接指定共享名。");
            });
            column=main;
            options.post(() -> {
                if (alive() && column.getParent() instanceof ScrollView scroll) scroll.scrollTo(0,0);
            });
        }

        private void openFolder(ShareAddress endpoint,String login,String pass,boolean save) {
            if (busy || !alive()) return;
            String name=alias==null ? "" : alias.getText().toString().trim();
            Library.Source source=app.library.prepareServer(name,endpoint,login);
            if (sheet.getCurrentFocus() instanceof EditText) hideKeyboard();
            busy=true;
            updateFields();
            TextView status=form.getVisibility()==View.VISIBLE ? hint : listHint;
            status.setTextColor(MUTED);
            status.setText(String.format(java.util.Locale.ROOT,"正在打开 %s…",endpoint.share()));
            app.workers.execute(() -> {
                try {
                    SmbShare.Account account=new SmbShare.Account(source.id(),endpoint,login,pass);
                    List<MediaRef> entries;
                    try (SmbShare share=new SmbShare(account)) { entries=share.list(""); }
                    Library.sort(entries);
                    String sealed=save ? Library.seal(source,pass) : "";
                    app.deliver(() -> {
                        if (!alive()) return;
                        password.getText().clear();
                        dismiss();
                        Library.Source saved=app.library.addServer(source,pass,sealed);
                        app.browser.openSource(saved,entries);
                    });
                } catch (Exception | LinkageError e) {
                    app.deliver(() -> {
                        if (!alive()) return;
                        status.setTextColor(SAND);
                        status.setText(e instanceof java.security.GeneralSecurityException
                                ? "无法加密保存密码，请取消保存后重试。" : loginError(e));
                        busy=false;
                        updateFields();
                    });
                }
            });
        }
    }

    void unlock(Library.Source source, Runnable done) {
        if (source.login().isEmpty()) {
            app.library.unlock(source,"");
            done.run();
            return;
        }
        begin("登录共享");
        current.setCanceledOnTouchOutside(false);
        current.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        note(source.location()+"\n"+source.login());
        EditText password=field("密码",InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
        button("登录",true,() -> {
            hideKeyboard();
            app.library.unlock(source,password.getText().toString());
            password.getText().clear();
            dismiss();
            done.run();
        });
        show();
    }

    void remove(Library.Source source) {
        begin("移除来源");
        note("从影院移除“"+source.label()+"”及相关播放记录，原文件将保留。");
        primary("移除",() -> { app.library.remove(source);app.browser.reload(); });
        link("取消",() -> {});
        show();
    }

    void clearHistory() {
        begin("清空播放记录");
        note("将同时清除这些视频的续播位置，原文件将保留。");
        primary("清空记录",() -> { app.library.clearHistory();app.browser.reload(); });
        link("取消",() -> {});
        show();
    }

    void formats() {
        begin("播放格式");
        label("眼镜输出");
        output();
        note("眼镜切回 2D 后若仍有两幅画面，请选「单画面」。播放 3D 视频时会保留单眼画面。");
        label("片源格式");
        note(app.inMovie() ? "按片源实际格式选择。左右 3D 需同时开启眼镜的 3D 模式。"
                : "在这里选择下一部视频的格式，也可以在播放时切换。");
        for (Projection.Mode m : Projection.Mode.values()) {
            button((p.mode==m?"✓   ":"")+m.title,p.mode==m,() -> {dismiss();app.setMode(m);});
        }
        show();
    }

    private void output() {
        choices(new String[]{"自动","单画面","左右双屏"},p.output.ordinal(),
                i -> app.setOutput(Projection.Output.values()[i]));
    }

    void picture() {
        begin("画面设置");
        toggle("首页显示「继续播放」",app.library.showContinueOnHome())
                .setOnCheckedChangeListener((v,show) -> app.setShowContinueOnHome(show));
        note("关闭后首页会隐藏上次观看的片名和进度，仍可从「最近播放」续播。");
        range("模拟瞳距",48,Math.round((p.ipd-52)*2),i -> p.setIpd(52+i*.5f),p::ipdText);
        note("通过左右画面的水平偏移调节重合度，仅作用于双屏。数值是模拟刻度。");
        link(app.panel==MainActivity.Panel.CALIBRATION?"结束双眼校准":"打开双眼校准",app::calibrate);
        if (p.mode.spherical())
            range("水平视场角",73,Math.round(p.fov-42),i -> p.setScale(42+i),p::scaleText);
        else range("画面缩放",85,Math.round(p.zoom*100)-65,i -> p.setScale((65+i)/100f),p::scaleText);
        if (app.inMovie() && p.mode.spherical()) link("GT 眼镜头控（实验）  ·  " +
                (app.tracking.tracking() ? "已开启" : app.tracking.enabled() ? "连接中" : "未开启"),this::tracking);
        label("眼镜输出");
        output();
        label("平面左右片源比例");
        choices(new String[]{"自动","半宽左右","全宽左右"},p.packing.ordinal(),i -> {
            p.packing=Projection.Packing.values()[i];
            app.pictureChanged();
        });
        toggle("交换片源的左右眼",p.swap).setOnCheckedChangeListener((v,b) -> {
            p.swap=b;
            app.pictureChanged();
        });
        if (app.inMovie()) link("音轨、字幕与倍速",this::tracks);
        link("恢复画面默认值",() -> { app.resetPicture(); picture(); });
        primary("完成",() -> {});
        show();
    }

    void tracking() {
        begin("GT 眼镜头控（实验）");
        note("状态  ·  "+app.tracking.state());
        note("用于雷鸟 GT 标准版的 180° / 360° 视频。仅在本次播放中启用，需要手机授予 USB 设备访问权限。");
        note("先将眼镜切换到随行模式。开启后看向正前方，保持头部静止约 2 秒。点手机准星可回正。若画面偏移或方向异常，请关闭头控，使用触控板环视。");
        if (app.tracking.enabled()) {
            primary("关闭眼镜头控",() -> { app.tracking.stop();app.recenter(); });
            link("重新回正",app::recenter);
        } else primary("请求授权并开启",app.tracking::start);
        link("取消",() -> {});
        show();
    }

    void tracks() {
        if (!app.inMovie()) return;
        begin("播放选项");
        note(app.playback.item.name());
        label("播放速度");
        float[] values={.75f,1f,1.25f,1.5f,2f};
        int selected=1;
        for (int i=0;i<values.length;i++) if (app.playback.speed()==values[i]) selected=i;
        choices(new String[]{"0.75×","1×","1.25×","1.5×","2×"},selected,i -> app.playback.speed(values[i]));
        for (int type : new int[]{C.TRACK_TYPE_AUDIO,C.TRACK_TYPE_TEXT}) {
            label(type==C.TRACK_TYPE_AUDIO?"音轨":"内嵌文字字幕");
            List<Playback.Track> tracks=app.playback.tracks(type);
            if (tracks.isEmpty()) note(type==C.TRACK_TYPE_AUDIO ? "无可用音轨" : "无可用字幕");
            else {
                for (Playback.Track track : tracks) button((track.selected()?"✓  ":"")+track.title(),
                        track.selected(),() -> { dismiss(); app.playback.select(type,track); });
                if (type==C.TRACK_TYPE_TEXT) link("关闭字幕",() -> app.playback.select(type,null));
            }
        }
        link("从头播放",() -> {app.playback.seek(0);app.playback.play();});
        link("返回媒体库",app::exitMovie);
        show();
    }
}
