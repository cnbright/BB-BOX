package app.bbbox.cinema;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Navigation stack for the display. Slow provider and network results are tied to one request. */
final class Browser {
    enum Section {
        HOME("媒体库"), LOCAL("本地视频"), LAN("局域网共享"), HISTORY("最近播放"), FOLDER("文件夹");
        final String title;
        Section(String title) { this.title = title; }
    }

    record Row(String title, String detail, Art.Icon icon, Runnable open, Runnable remove) {}

    static final class Page {
        final Section section;
        final String title;
        final String path;
        final Library.Source source;
        final List<Row> rows = new ArrayList<>();
        String error = "";
        boolean loading;
        int offset;

        Page(Section section, String title, Library.Source source, String path) {
            this.section = section;
            this.title = title;
            this.source = source;
            this.path = path;
        }
        Page(Section section) { this(section, section.title, null, ""); }
        String trail() {
            if (source == null) return "媒体库";
            return (source.remote() ? "局域网共享" : "本地视频") + "   /   " + source.label();
        }
    }

    static final int PAGE_SIZE = 6;
    final MainActivity app;
    final Library library;
    private final Deque<Page> previous = new ArrayDeque<>();
    Page page = new Page(Section.HOME);
    private int request;
    private float scrollRest;

    Browser(MainActivity app, Library library) {
        this.app = app;
        this.library = library;
    }

    boolean home() { return page.section == Section.HOME; }

    void visit(Section section) {
        request++;
        previous.clear();
        if (section != Section.HOME) previous.push(new Page(Section.HOME));
        page = new Page(section);
        app.updateDiscovery();
        scrollRest = 0;
        app.centerCursor();
        reload();
    }

    void back() {
        request++;
        page = previous.isEmpty() ? new Page(Section.HOME) : previous.pop();
        app.updateDiscovery();
        scrollRest = 0;
        app.centerCursor();
        if (page.section == Section.FOLDER && !page.loading) app.refresh();
        else reload();
    }

    void openSource(Library.Source source) {
        openSource(source, null);
    }

    void openSource(Library.Source source, List<MediaRef> firstListing) {
        if (source.remote() && library.account(source) == null) {
            app.sheets.unlock(source, () -> openSource(source));
            return;
        }
        app.tracking.stop();
        if (app.inMovie()) app.playback.stop();
        app.panel = MainActivity.Panel.NONE;
        if (page.section != (source.remote() ? Section.LAN : Section.LOCAL))
            visit(source.remote() ? Section.LAN : Section.LOCAL);
        enter(source, source.label(), "", firstListing);
    }

    private void enter(Library.Source source, String title, String path, List<MediaRef> listing) {
        previous.push(page);
        page = new Page(Section.FOLDER, title, source, path);
        app.updateDiscovery();
        scrollRest = 0;
        app.centerCursor();
        if (listing == null) reload();
        else {
            request++;
            displayEntries(listing);
        }
    }

    private void displayEntries(List<MediaRef> entries) {
        Library.Source source = page.source;
        page.loading = false;
        for (MediaRef e : entries) {
            page.rows.add(new Row(e.name(), e.detail(), e.folder() ? Art.Icon.FOLDER : Art.Icon.VIDEO,
                    e.folder() ? () -> enter(source, e.name(), e.path(), null) : () -> app.open(e), null));
        }
        advance(0);
    }

    void scroll(float dy) {
        scrollRest += dy;
        int n = (int)(scrollRest / 36);
        if (n != 0) {
            scrollRest -= n * 36;
            advance(n);
        }
    }

    void advance(int n) {
        int max = Math.max(0, page.rows.size() - PAGE_SIZE);
        page.offset = Math.min(max, Math.max(0, page.offset + n));
        app.refresh();
    }

    void byPage(int delta) {
        if (delta > 0 && page.offset + PAGE_SIZE >= page.rows.size()) return;
        page.offset = Math.max(0, page.offset + delta * PAGE_SIZE);
        app.refresh();
    }

    void reload() {
        int id = ++request;
        Page current = page;
        current.error = "";
        current.rows.clear();
        switch (current.section) {
            case HOME -> { }
            case HISTORY -> {
                for (Library.Recent r : library.history) current.rows.add(new Row(
                        r.item().name(), r.detail(), Art.Icon.VIDEO, () -> app.open(r.item()), null));
            }
            case LOCAL, LAN -> {
                boolean remote = current.section == Section.LAN;
                if (remote) {
                    SmbDiscovery discovery = app.discovery;
                    current.rows.add(new Row(discovery.status(), "重新扫描", Art.Icon.REFRESH,
                            discovery::restart, null));
                    for (SmbDevice d : discovery.devices())
                        current.rows.add(new Row(d.name(), d.detail(), Art.Icon.SERVER,
                                () -> app.sheets.device(d), null));
                } else {
                    current.rows.add(new Row("添加本地文件夹", "在手机上授权访问", Art.Icon.ADD,
                            () -> app.pick(true), null));
                    current.rows.add(new Row("打开单个视频", "使用系统文件选择器", Art.Icon.VIDEO,
                            () -> app.pick(false), null));
                }
                for (Library.Source s : library.sources(remote)) {
                    current.rows.add(new Row(s.label(), remote ? "已保存  ·  " + s.detail() : s.detail(),
                            remote ? Art.Icon.SERVER : Art.Icon.FOLDER,
                            () -> openSource(s), () -> app.sheets.remove(s)));
                }
                if (remote) current.rows.add(new Row("手动添加 SMB 共享", "填写主机和共享名", Art.Icon.ADD,
                        () -> app.sheets.server(), null));
            }
            case FOLDER -> {
                Library.Source source = current.source;
                SmbShare.Account account = source.remote() ? library.account(source) : null;
                if (source.remote() && account == null) {
                    current.loading = false;
                    current.error = "需要登录，请在手机上输入密码。";
                    app.sheets.unlock(source, this::reload);
                } else {
                    current.loading = true;
                    app.workers.execute(() -> {
                        try {
                            List<MediaRef> entries;
                            if (source.remote()) {
                                try (SmbShare share = new SmbShare(account)) {
                                    entries = share.list(current.path);
                                }
                            } else {
                                entries = library.listLocal(source, current.path);
                            }
                            Library.sort(entries);
                            app.deliver(() -> {
                                if (id != request || current != page) return;
                                displayEntries(entries);
                            });
                        } catch (Exception | LinkageError e) {
                            app.deliver(() -> {
                                if (id != request || page != current) return;
                                current.loading = false;
                                if (source.remote()) {
                                    current.error = SmbShare.message(e);
                                    if (SmbShare.loginRejected(e)) library.forgetPassword(source);
                                } else {
                                    current.error = "没有访问权限或文件夹已移动，请重新添加。";
                                }
                                app.refresh();
                            });
                        }
                    });
                }
            }
        }
        if (current.section != Section.FOLDER) current.offset = Math.max(0, Math.min(
                current.offset, ((current.rows.size() - 1) / PAGE_SIZE) * PAGE_SIZE));
        app.refresh();
    }
}
