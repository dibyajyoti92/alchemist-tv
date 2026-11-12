package com.gathin.tvhome;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The full-screen news deck (Alchemist fork): one story at a time with its picture, headline and Sonnet summary, a QR
 * to read the article on a phone, and topic chips. Left and Right flip stories, Up reaches the chips, Back goes Home.
 * Reads the list Home cached (news.json), so it opens at once.
 */
public class NewsActivity extends Activity {
    static final String STORY_ID = "story_id";
    private static final int PHOTO_W = 820, PHOTO_H = 680, IMAGE_BYTES = 2 * 1024 * 1024, DECK_BARS = 8;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService images = Executors.newFixedThreadPool(2);
    private final LruCache<String, Bitmap> qrs = new LruCache<>(8);
    private List<NewsFeed.Story> all = new ArrayList<>(), shown = new ArrayList<>();
    private final List<TextView> chips = new ArrayList<>();
    private final List<ImageView> deckBars = new ArrayList<>();
    private int index;
    /** The story on screen: image and QR loads for any other one stop before downloading or decoding. */
    private volatile NewsFeed.Story want;
    /** The topic chip that filtered the deck ("all" at first); focusing it again keeps your place. */
    private String filter = "all";
    private float density;
    private ImageView bg, photo, qr;
    private View tint, qrBox, story, root;
    private TextView title, meta, summary, count;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_news);
        density = getResources().getDisplayMetrics().density;
        root = findViewById(R.id.newsRoot);
        bg = findViewById(R.id.newsBg);
        tint = findViewById(R.id.newsTint);
        photo = findViewById(R.id.newsPhoto);
        photo.setClipToOutline(true);
        story = findViewById(R.id.newsStory);
        title = findViewById(R.id.newsStoryTitle);
        meta = findViewById(R.id.newsStoryMeta);
        summary = findViewById(R.id.newsStorySummary);
        count = findViewById(R.id.newsCount);
        qr = findViewById(R.id.newsQr);
        qrBox = findViewById(R.id.newsQrBox);
        LinearLayout bars = findViewById(R.id.newsDeckBars);
        for (int i = 0; i < DECK_BARS; i++) {
            ImageView bar = new ImageView(this);
            bar.setBackground(getDrawable(R.drawable.bg_news_bar).mutate());
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            if (i < DECK_BARS - 1) lp.setMarginEnd((int) (4 * density));
            bars.addView(bar, lp);
            deckBars.add(bar);
        }
        all = NewsFeed.parse(read(NewsLine.cache(this)));
        shown = new ArrayList<>(all);
        String want = getIntent().getStringExtra(STORY_ID);
        for (int i = 0; i < shown.size(); i++) if (shown.get(i).id.equals(want)) index = i;
        setUpChips();
        root.requestFocus();
        if (shown.isEmpty()) finish();
        else show();
    }

    private void setUpChips() {
        LinearLayout row = findViewById(R.id.newsChips);
        List<String> keys = new ArrayList<>();
        keys.add("all");
        keys.addAll(NewsFeed.topics(all));
        LayoutInflater inflater = LayoutInflater.from(this);
        for (String key : keys) {
            TextView chip = (TextView) inflater.inflate(R.layout.item_news_chip, row, false);
            chip.setText("all".equals(key) ? getString(R.string.news_all) : NewsFeed.label(key));
            chip.setTag(key);
            chip.setOnFocusChangeListener((v, focused) -> {
                if (!focused || v.getTag().equals(filter)) return;
                filter = (String) v.getTag();
                shown = NewsFeed.byTopic(all, filter);
                index = 0;
                show();
            });
            row.addView(chip);
            chips.add(chip);
        }
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        View f = getCurrentFocus();
        boolean onChip = f != null && chips.contains(f);
        if (onChip) {
            if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                root.requestFocus();
                return true;
            }
            if (keyCode == KeyEvent.KEYCODE_DPAD_UP) return true;
            int at = chips.indexOf(f), step = keyCode == KeyEvent.KEYCODE_DPAD_RIGHT ? 1 : keyCode == KeyEvent.KEYCODE_DPAD_LEFT ? -1 : 0;
            if (step != 0) {
                int to = at + step;
                if (to >= 0 && to < chips.size()) chips.get(to).requestFocus();
                return true;
            }
            return super.onKeyDown(keyCode, event);
        }
        switch (keyCode) {
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (index < shown.size() - 1) {
                    index++;
                    show();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (index > 0) {
                    index--;
                    show();
                }
                return true;
            case KeyEvent.KEYCODE_DPAD_UP:
                if (!chips.isEmpty()) chips.get(currentChip()).requestFocus();
                return true;
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_ENTER:
                return true;
            default:
                return super.onKeyDown(keyCode, event);
        }
    }

    /** The chip for the topic on show: "All" while every story is shown. */
    private int currentChip() {
        for (int i = 0; i < chips.size(); i++) if (filter.equals(chips.get(i).getTag())) return i;
        return 0;
    }

    private void show() {
        if (shown.isEmpty()) return;
        NewsFeed.Story s = shown.get(index);
        want = s;
        title.setText(s.title);
        meta.setText(NewsFeed.label(s.topic) + (s.source.isEmpty() ? "" : " · " + s.source) + " · "
                + NewsFeed.age(s.published, System.currentTimeMillis() / 1000));
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(NewsFeed.color(s.topic));
        dot.setSize((int) (6 * density), (int) (6 * density));
        meta.setCompoundDrawablesRelativeWithIntrinsicBounds(dot, null, null, null);
        summary.setText(s.summary);
        summary.setVisibility(s.summary.isEmpty() ? View.GONE : View.VISIBLE);
        count.setText(getString(R.string.news_count, index + 1, shown.size()));
        int slots = Math.min(DECK_BARS, shown.size()), at = shown.size() <= 1 ? 0 : index * (slots - 1) / (shown.size() - 1);
        for (int i = 0; i < DECK_BARS; i++) {
            ImageView bar = deckBars.get(i);
            bar.setVisibility(i < slots ? View.VISIBLE : View.INVISIBLE);
            ((ClipDrawable) ((LayerDrawable) bar.getBackground()).findDrawableByLayerId(android.R.id.progress))
                    .setLevel(i <= at ? 10_000 : 0);
        }
        layout(s.thin || s.image.isEmpty());
        bg.setImageDrawable(null);
        photo.setImageDrawable(null);
        if (!s.image.isEmpty()) loadPhoto(s);
        loadQr(s);
    }

    /** Thin: no picture panel; the headline larger across the left two-thirds over the topic's colour. */
    private void layout(boolean thin) {
        NewsFeed.Story s = shown.get(index);
        photo.setVisibility(thin ? View.GONE : View.VISIBLE);
        tint.setVisibility(thin ? View.VISIBLE : View.GONE);
        if (thin) tint.setBackground(new ColorDrawable((NewsFeed.color(s.topic) & 0x00FFFFFF) | 0x59000000));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, thin ? 34 : 27);
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) story.getLayoutParams();
        lp.setMarginStart((int) ((thin ? 48 : 500) * density));
        lp.setMarginEnd((int) ((thin ? 320 : 48) * density));
        story.setLayoutParams(lp);
        View foot = findViewById(R.id.newsFoot);
        ViewGroup.MarginLayoutParams fp = (ViewGroup.MarginLayoutParams) foot.getLayoutParams();
        fp.setMarginStart((int) ((thin ? 48 : 500) * density));
        foot.setLayoutParams(fp);
    }

    private void loadPhoto(NewsFeed.Story s) {
        images.execute(() -> {
            if (want != s) return;   // flipped on before this load started
            Bitmap b = null;
            try {
                byte[] bytes = Http.get(s.image, Collections.<String, String>emptyMap(), 15_000, IMAGE_BYTES);
                if (want != s) return;
                b = decode(bytes);
            } catch (IOException | OutOfMemoryError ignored) {
                // no picture: the dark panel stays
            }
            Bitmap pic = b, blur = b == null ? null : blur(b);
            main.post(() -> {
                if (isFinishing() || shown.isEmpty() || shown.get(index) != s) return;   // flipped on meanwhile
                if (pic == null) {
                    layout(true);
                    return;
                }
                photo.setImageBitmap(pic);
                bg.setImageBitmap(blur);
            });
        });
    }

    private void loadQr(NewsFeed.Story s) {
        Bitmap cached = qrs.get(s.id);
        qr.setImageBitmap(cached);
        qrBox.setVisibility(cached == null ? View.INVISIBLE : View.VISIBLE);
        if (cached != null) return;
        String base = getString(R.string.worker_url).replaceAll("/+$", ""), token = getString(R.string.worker_token);
        images.execute(() -> {
            if (want != s) return;
            Bitmap b = null;
            try {
                byte[] gif = Http.get(base + "/news/qr?id=" + URLEncoder.encode(s.id, "UTF-8"),
                        Collections.singletonMap("Authorization", "Bearer " + token), 15_000, 64 * 1024);
                b = BitmapFactory.decodeByteArray(gif, 0, gif.length);
            } catch (IOException ignored) {
                // no QR: the box stays hidden
            }
            Bitmap code = b;
            main.post(() -> {
                if (code == null || isFinishing()) return;
                qrs.put(s.id, code);
                if (!shown.isEmpty() && shown.get(index) == s) {
                    qr.setImageBitmap(code);
                    qrBox.setVisibility(View.VISIBLE);
                }
            });
        });
    }

    /** A blur without RenderEffect (API 31): down to 1/16 and back up, filtered. */
    private static Bitmap blur(Bitmap b) {
        Bitmap small = Bitmap.createScaledBitmap(b, Math.max(1, b.getWidth() / 16), Math.max(1, b.getHeight() / 16), true);
        return Bitmap.createScaledBitmap(small, b.getWidth() / 2, b.getHeight() / 2, true);
    }

    private static Bitmap decode(byte[] bytes) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (bounds.outWidth <= 0) return null;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = Math.max(1, Math.min(bounds.outWidth / PHOTO_W, bounds.outHeight / PHOTO_H));
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
    }

    private static String read(File f) {
        try {
            return f.isFile() ? new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8) : null;
        } catch (IOException e) {
            return null;
        }
    }

    @Override
    protected void onDestroy() {
        images.shutdownNow();
        super.onDestroy();
    }
}
