package app.searchbridge.browser;

import static android.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static android.view.ViewGroup.LayoutParams.WRAP_CONTENT;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.graphics.Insets;
import androidx.core.view.OneShotPreDrawListener;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.DefaultItemAnimator;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/** The local tab overview recycles card views and never creates WebViews of its own. */
final class TabGridView extends LinearLayout {
    private static final Object PREVIEW_CHANGED = new Object();
    private static final Object SELECTION_CHANGED = new Object();

    interface Actions {
        View emptyState();
        void open(TabGridView source, BrowserData.Tab tab);
        void close(TabGridView source, BrowserData.Tab tab);
        void menu(TabGridView source, BrowserData.Tab tab, View anchor);
        void switchGroup(TabGridView source, boolean secret);
    }

    private final SettingsView.Palette palette;
    private final TabPreviews previews;
    private final Actions actions;
    private final View spaceSelector;
    private final LinearLayout searchBar;
    private final boolean privateGroup;
    private final int searchTravel;
    private boolean foreground = true, parked;
    private final EditText search;
    private final Glyph clearQuery;
    private final FrameLayout results;
    private final RecyclerView grid;
    private final GridLayoutManager layout;
    private final TextView empty;
    private final Cards cards = new Cards();
    private final ArrayList<Tile> source = new ArrayList<>();
    private View noTabs;
    private boolean compact;
    private boolean cancelingSwipe;
    private final int touchSlop;
    private final int[] windowPosition = new int[2];
    private float swipeStartX, swipeStartY;
    private boolean swipeFromBlank, swipeFromEmptyAction, swipeRejected, horizontalSwipe;

    TabGridView(Activity host, List<BrowserData.Tab> tabs, BrowserData.Tab active,
                SettingsView.Palette palette, TabPreviews previews,
                View spaceSelector, boolean privateGroup, Actions actions) {
        super(host);
        this.palette = palette;
        this.previews = previews;
        this.actions = actions;
        this.privateGroup = privateGroup;
        touchSlop = ViewConfiguration.get(host).getScaledTouchSlop();
        setOrientation(VERTICAL);
        setFocusableInTouchMode(true);

        this.spaceSelector = spaceSelector;
        LinearLayout.LayoutParams spaces = new LinearLayout.LayoutParams(MATCH_PARENT, dp(44));
        spaces.bottomMargin = dp(4);
        addView(spaceSelector, spaces);
        searchTravel = dp(4) + spaces.height + spaces.bottomMargin - dp(12);
        setPadding(0, dp(privateGroup ? 12 : 4), 0, 0);
        spaceSelector.setVisibility(privateGroup ? GONE : VISIBLE);

        searchBar = new LinearLayout(host);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setPaddingRelative(dp(8), 0, dp(4), 0);
        searchBar.setBackground(shape(palette.field(), 16, palette.line()));
        searchBar.setMinimumHeight(dp(48));
        Glyph magnifier = new Glyph(host, "search", palette.muted());
        magnifier.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        searchBar.addView(magnifier, dp(35), dp(44));

        search = new EditText(host);
        search.setTextColor(palette.ink());
        search.setHintTextColor(palette.muted());
        search.setHint(R.string.tab_grid_search);
        search.setTextSize(15);
        search.setSelectAllOnFocus(false);
        search.setSingleLine(true);
        search.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        search.setFilters(new InputFilter[] { new InputFilter.LengthFilter(256) });
        search.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING);
        search.setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO);
        search.setBackground(null);
        search.setPaddingRelative(dp(3), dp(5), 0, dp(5));
        search.setOnEditorActionListener((view, action, event) ->
                action == EditorInfo.IME_ACTION_DONE && dismissSearch());
        searchBar.addView(search, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));

        clearQuery = icon("close", R.string.tab_grid_clear_search, palette.muted());
        clearQuery.setOnClickListener(view -> search.setText(""));
        clearQuery.setVisibility(INVISIBLE);
        searchBar.addView(clearQuery, dp(48), dp(48));

        LinearLayout.LayoutParams searchParams = new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
        searchParams.bottomMargin = dp(10);
        addView(searchBar, searchParams);

        results = new FrameLayout(host);
        addView(results, new LinearLayout.LayoutParams(MATCH_PARENT, 0, 1));
        grid = new RecyclerView(host) {
            @Override public boolean dispatchTouchEvent(MotionEvent event) {
                cancelingSwipe = event.getActionMasked() == MotionEvent.ACTION_CANCEL;
                try {
                    return super.dispatchTouchEvent(event);
                } finally {
                    cancelingSwipe = false;
                }
            }
        };
        // Keep adapter order and position the first item in the bottom-right slot.
        layout = new GridLayoutManager(host, 2, RecyclerView.VERTICAL, true);
        grid.setLayoutDirection(LAYOUT_DIRECTION_RTL);
        grid.setLayoutManager(layout);
        grid.setHasFixedSize(true);
        grid.setClipToPadding(false);
        grid.setPadding(0, 0, 0, dp(6));
        if (MotionUi.enabled()) {
            DefaultItemAnimator animator = new DefaultItemAnimator();
            animator.setRemoveDuration(155);
            animator.setMoveDuration(205);
            animator.setSupportsChangeAnimations(false);
            grid.setItemAnimator(animator);
        } else {
            grid.setItemAnimator(null);
        }
        grid.setAdapter(cards);
        new ItemTouchHelper(new Swipe()).attachToRecyclerView(grid);
        results.addView(grid, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

        empty = text(palette.muted(), 14, false);
        empty.setGravity(Gravity.CENTER);
        empty.setText(R.string.tab_grid_no_results);
        empty.setPadding(dp(16), dp(20), dp(16), dp(20));
        results.addView(empty, new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, Gravity.TOP));

        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence value, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence value, int start, int before, int count) {
                if (foreground && !parked) refresh(true);
            }
            @Override public void afterTextChanged(Editable value) { }
        });
        setTabs(tabs, active);
    }

    void setTabs(List<BrowserData.Tab> tabs, BrowserData.Tab current) {
        source.clear();
        // Pins remain first, with the original ordering preserved within each partition.
        for (BrowserData.Tab tab : tabs) if (tab.pinned) source.add(tileFor(tab, tab == current));
        for (BrowserData.Tab tab : tabs) if (!tab.pinned) source.add(tileFor(tab, tab == current));
        refresh(false);
    }

    void pageChanged(BrowserData.Tab tab) {
        for (int i = 0; i < source.size(); i++) {
            Tile tile = source.get(i);
            if (tile.tab != tab) continue;
            if (!tile.url.equals(tab.url) || !tile.title.equals(titleFor(tab, tile.host))) {
                source.set(i, tileFor(tab, tile.selected));
                refresh(false);
            }
            return;
        }
    }

    void setCompact(boolean enabled) {
        if (compact == enabled) return;
        compact = enabled;
        grid.requestLayout();
    }

    void setForegroundGroup(boolean active) {
        foreground = active;
        setImportantForAccessibility(active ? IMPORTANT_FOR_ACCESSIBILITY_AUTO
                : IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        if (!active) {
            endGroupSwipe();
            dismissSearch();
            // Reset on departure, including when a second tap reverses the slide
            // before park() has a chance to detach the outgoing group.
            if (search.length() != 0) {
                search.setText("");
                clearQuery.setVisibility(INVISIBLE);
            }
            grid.stopScroll();
            if (grid.getItemAnimator() != null) grid.getItemAnimator().endAnimations();
        }
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            endGroupSwipe();
            swipeStartX = event.getX();
            swipeStartY = event.getY();
            if (foreground && isInSwipeArea(event)) {
                swipeFromEmptyAction = noTabs != null && hitsControl(noTabs,
                        swipeStartX - results.getX() - noTabs.getX(),
                        swipeStartY - results.getY() - noTabs.getY());
                swipeFromBlank = !swipeFromEmptyAction;
            }
        } else if (action == MotionEvent.ACTION_POINTER_DOWN) {
            swipeRejected = true;
        } else if ((action == MotionEvent.ACTION_MOVE || action == MotionEvent.ACTION_UP && swipeFromEmptyAction)
                && (swipeFromBlank || swipeFromEmptyAction) && !swipeRejected && !horizontalSwipe) {
            float dx = Math.abs(event.getX() - swipeStartX);
            float dy = Math.abs(event.getY() - swipeStartY);
            // Cancel a click if the finger drags across the wide empty-state action.
            if (dx > touchSlop && dx > 1.25f * dy) horizontalSwipe = true;
            else if (dy > touchSlop) swipeRejected = true;
        }

        boolean handleSwipe = swipeFromBlank || horizontalSwipe;
        boolean handled = super.dispatchTouchEvent(event);
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            float distance = event.getX() - swipeStartX;
            boolean towardsPrivate = (distance < 0) != (getLayoutDirection() == LAYOUT_DIRECTION_RTL);
            boolean switchGroup = action == MotionEvent.ACTION_UP && foreground && swipeFromBlank
                    && horizontalSwipe && !swipeRejected
                    && Math.abs(distance) >= Math.max(dp(48), touchSlop * 3)
                    && Math.abs(distance) > Math.abs(event.getY() - swipeStartY)
                    && towardsPrivate != privateGroup;
            endGroupSwipe();
            if (switchGroup) actions.switchGroup(this, towardsPrivate);
        }
        return handled || handleSwipe;
    }

    @Override public boolean onInterceptTouchEvent(MotionEvent event) {
        return !foreground || horizontalSwipe || super.onInterceptTouchEvent(event);
    }

    private void endGroupSwipe() {
        swipeFromBlank = swipeFromEmptyAction = swipeRejected = horizontalSwipe = false;
    }

    private boolean isInSwipeArea(MotionEvent event) {
        float x = event.getX() - results.getX();
        float y = event.getY() - results.getY();
        if (x < 0 || y < 0 || x >= results.getWidth() || y >= results.getHeight()) return false;
        if (grid.findChildViewUnder(x - grid.getX(), y - grid.getY()) != null) return false;

        // Leave the system Back gesture its own area even when the grid stretches edge to edge.
        View root = getRootView();
        root.getLocationOnScreen(windowPosition);
        float windowX = event.getRawX() - windowPosition[0];
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(this);
        Insets gestures = insets == null ? Insets.NONE : insets.getInsets(WindowInsetsCompat.Type.systemGestures());
        int leftEdge = Math.max(dp(16), gestures.left);
        int rightEdge = Math.max(dp(16), gestures.right);
        return windowX >= leftEdge && windowX < root.getWidth() - rightEdge;
    }

    private static boolean hitsControl(View view, float x, float y) {
        if (view.getVisibility() != VISIBLE || x < 0 || y < 0 || x >= view.getWidth() || y >= view.getHeight()) {
            return false;
        }
        if (view.isClickable() || view.isLongClickable()) return true;
        if (view instanceof ViewGroup parent) {
            float contentX = x + parent.getScrollX();
            float contentY = y + parent.getScrollY();
            for (int i = 0; i < parent.getChildCount(); i++) {
                View child = parent.getChildAt(i);
                if (hitsControl(child, contentX - child.getX(), contentY - child.getY())) return true;
            }
        }
        return false;
    }

    boolean hasTabs() {
        return !source.isEmpty();
    }

    // Only the two live result containers move. The selected search field tracks the
    // space row independently. Neither card contents nor layout change on each frame.
    void slide(float privateAmount, float width, boolean bothSearchable) {
        float offset = (privateGroup ? 1f : 0f) - privateAmount;
        results.setTranslationX(width * offset);
        searchBar.setTranslationY(searchTravel * offset);
        searchBar.setAlpha(bothSearchable ? (foreground ? 1f : 0f) : 1f - Math.abs(offset));
        if (!privateGroup) {
            spaceSelector.setTranslationY(-dp(16) * privateAmount);
            spaceSelector.setAlpha(Math.max(0f, 1f - 1.5f * privateAmount));
        }
    }

    // Keep an empty, detached layout for the next switch, without retaining listings,
    // a search query or private titles. Recycling also invalidates pending search diffs.
    void park() {
        parked = true;
        grid.swapAdapter(null, true);
        cards.submitList(null);
        source.clear();
    }

    void restoreGroup(List<BrowserData.Tab> tabs, BrowserData.Tab current) {
        parked = false;
        setTabs(tabs, current);
        grid.swapAdapter(cards, true);
        grid.scrollToPosition(0);
        updateEmpty();
    }

    void refreshPreviews() {
        cards.notifyItemRangeChanged(0, cards.getItemCount(), PREVIEW_CHANGED);
    }

    View visiblePreview(BrowserData.Tab tab) {
        for (int i = 0; i < grid.getChildCount(); i++) {
            View child = grid.getChildAt(i);
            if (child instanceof TabCard card && card.tab == tab && card.getAlpha() == 1f) {
                return card.preview;
            }
        }
        return null;
    }

    void revealForTransition(BrowserData.Tab tab) {
        List<Tile> tiles = cards.getCurrentList();
        for (int i = 0; i < tiles.size(); i++) {
            if (tiles.get(i).tab == tab) {
                grid.scrollToPosition(i);
                return;
            }
        }
    }

    String query() {
        return search.getText().toString();
    }

    boolean hasActiveSearch() {
        return search.hasFocus() || search.length() != 0;
    }

    View searchSurface() {
        return searchBar;
    }

    void setQuery(String value) {
        if (value != null && !TextUtils.equals(value, search.getText())) {
            search.setText(value);
            search.setSelection(search.length());
        }
    }

    boolean dismissSearch() {
        return dismissSearch(true);
    }

    View focusedSearch() {
        return search.hasFocus() ? search : null;
    }

    boolean dismissSearch(boolean hideKeyboard) {
        if (!search.hasFocus()) return false;
        if (hideKeyboard) hideSearchKeyboard();
        requestFocus();
        return true;
    }

    @Override protected void onDetachedFromWindow() {
        endGroupSwipe();
        if (search.hasFocus()) {
            hideSearchKeyboard();
            search.clearFocus();
        }
        super.onDetachedFromWindow();
    }

    private void hideSearchKeyboard() {
        InputMethodManager keyboard = getContext().getSystemService(InputMethodManager.class);
        if (keyboard != null) keyboard.hideSoftInputFromWindow(search.getWindowToken(), 0);
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        boolean landscape = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        int threeColumnsAt = landscape ? 490 : 580;
        int desired = width >= dp(615) ? 4 : width >= dp(threeColumnsAt) ? 3 : 2;
        if (desired != layout.getSpanCount()) layout.setSpanCount(desired);
        super.onMeasure(widthSpec, heightSpec);
    }

    private void refresh(boolean fromSearch) {
        String filter = query().trim();
        clearQuery.setVisibility(filter.isEmpty() ? INVISIBLE : VISIBLE);
        ArrayList<Tile> matches = new ArrayList<>();
        for (Tile tile : source) {
            if (filter.isEmpty() || includes(tile.title, filter) || includes(tile.url, filter)) matches.add(tile);
        }
        cards.submitList(matches, () -> {
            if (fromSearch) grid.scrollToPosition(0);
            if (matches.isEmpty() && isAttachedToWindow() && grid.getItemAnimator() != null) {
                OneShotPreDrawListener.add(grid, () -> grid.getItemAnimator().isRunning(this::updateEmpty));
            } else {
                updateEmpty();
            }
        });
    }

    private void updateEmpty() {
        if (parked) return;
        boolean noSource = source.isEmpty();
        boolean noMatches = cards.getCurrentList().isEmpty();
        empty.setVisibility(!noSource && noMatches ? VISIBLE : GONE);
        if (noSource && noMatches && noTabs == null) {
            noTabs = actions.emptyState();
            results.addView(noTabs, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));
        }
        if (noTabs != null) noTabs.setVisibility(noSource && noMatches ? VISIBLE : GONE);
        if (noSource && noMatches) {
            dismissSearch();
            if (search.length() != 0) search.setText("");
        }
        searchBar.setVisibility(noSource && noMatches ? GONE : VISIBLE);
    }

    private static boolean includes(String text, String filter) {
        for (int i = 0; i <= text.length() - filter.length(); i++) {
            if (text.regionMatches(true, i, filter, 0, filter.length())) return true;
        }
        return false;
    }

    private record Tile(BrowserData.Tab tab, String title, String url, String host, boolean pinned, boolean selected) { }

    private static final DiffUtil.ItemCallback<Tile> TILE_DIFF = new DiffUtil.ItemCallback<>() {
        @Override public boolean areItemsTheSame(Tile before, Tile after) { return before.tab == after.tab; }
        @Override public boolean areContentsTheSame(Tile before, Tile after) { return before.equals(after); }
        @Override public Object getChangePayload(Tile before, Tile after) {
            return before.url.equals(after.url) && before.title.equals(after.title) && before.pinned == after.pinned
                    ? SELECTION_CHANGED : null;
        }
    };

    private final class Cards extends ListAdapter<Tile, Card> {
        Cards() { super(TILE_DIFF); }

        @Override public Card onCreateViewHolder(ViewGroup parent, int type) {
            TabCard view = new TabCard();
            RecyclerView.LayoutParams params = new RecyclerView.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            params.setMargins(dp(4), 0, dp(4), dp(10));
            view.setLayoutParams(params);
            return new Card(view);
        }

        @Override public void onBindViewHolder(Card item, int position) {
            item.view.bind(getItem(position));
        }

        @Override public void onBindViewHolder(Card item, int position, List<Object> payloads) {
            if (payloads.size() == 1 && payloads.get(0) == PREVIEW_CHANGED) {
                item.view.bindPreview(getItem(position).tab);
            } else if (payloads.size() == 1 && payloads.get(0) == SELECTION_CHANGED) {
                item.view.bindSelection(getItem(position).selected);
            } else {
                super.onBindViewHolder(item, position, payloads);
            }
        }

        @Override public void onViewRecycled(Card item) {
            item.view.clear();
        }
    }

    private final class Card extends RecyclerView.ViewHolder {
        final TabCard view;

        Card(TabCard view) {
            super(view);
            this.view = view;
        }
    }

    private final class Swipe extends ItemTouchHelper.SimpleCallback {
        Swipe() { super(0, ItemTouchHelper.LEFT | ItemTouchHelper.RIGHT); }

        @Override public int getSwipeDirs(RecyclerView parent, RecyclerView.ViewHolder holder) {
            return swipeFromBlank ? 0 : super.getSwipeDirs(parent, holder);
        }

        @Override public boolean onMove(RecyclerView parent, RecyclerView.ViewHolder moving,
                                        RecyclerView.ViewHolder target) { return false; }

        @Override public float getSwipeThreshold(RecyclerView.ViewHolder holder) {
            if (cancelingSwipe) return Float.POSITIVE_INFINITY;
            return .40f * holder.itemView.getWidth() / Math.max(1, grid.getWidth());
        }

        @Override public float getSwipeEscapeVelocity(float defaultValue) {
            return cancelingSwipe ? Float.POSITIVE_INFINITY : defaultValue;
        }

        @Override public long getAnimationDuration(RecyclerView parent, int type, float dx, float dy) {
            return MotionUi.enabled() ? 175 : 0;
        }

        @Override public void onChildDraw(Canvas canvas, RecyclerView parent, RecyclerView.ViewHolder holder,
                                          float dx, float dy, int state, boolean activeGesture) {
            super.onChildDraw(canvas, parent, holder, dx, dy, state, activeGesture);
            float width = Math.max(1, holder.itemView.getWidth());
            holder.itemView.setAlpha(1f - Math.min(1f, Math.abs(dx) / width) * .85f);
        }

        @Override public void clearView(RecyclerView parent, RecyclerView.ViewHolder holder) {
            super.clearView(parent, holder);
            holder.itemView.setAlpha(1f);
        }

        @Override public void onSwiped(RecyclerView.ViewHolder holder, int direction) {
            BrowserData.Tab tab = ((Card) holder).view.tab;
            if (tab != null && isAttachedToWindow()) actions.close(TabGridView.this, tab);
        }
    }

    private final class TabCard extends LinearLayout {
        private BrowserData.Tab tab;
        private final View preview;
        private final ImageView image;
        private final Glyph placeholder;
        private final Glyph pin;
        private final Glyph close;
        private final TextView title;
        private final TextView host;
        private final Glyph more;
        private boolean privatePreviewStyle;

        TabCard() {
            super(TabGridView.this.getContext());
            setLayoutDirection(LAYOUT_DIRECTION_LOCALE);
            setOrientation(VERTICAL);
            setPadding(dp(3), 0, dp(3), dp(3));
            setFocusable(true);
            setClipToOutline(true);
            setOnClickListener(view -> {
                if (tab != null) actions.open(TabGridView.this, tab);
            });
            MotionUi.press(this);

            FrameLayout panel = new FrameLayout(getContext()) {
                @Override protected void onMeasure(int widthSpec, int heightSpec) {
                    int width = MeasureSpec.getSize(widthSpec);
                    int height = compact
                            ? Math.max(dp(88), Math.min(dp(164), Math.round(width * .67f)))
                            : Math.min(dp(320), Math.round(width * 1.17f));
                    super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
                }
            };
            preview = panel;
            panel.setClipToOutline(true);

            image = new ImageView(getContext()) {
                private final Matrix crop = new Matrix();

                @Override public void setImageBitmap(Bitmap bitmap) {
                    super.setImageBitmap(bitmap);
                    updateCrop();
                }

                @Override protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
                    super.onSizeChanged(width, height, oldWidth, oldHeight);
                    updateCrop();
                }

                private void updateCrop() {
                    if (getDrawable() == null || getWidth() == 0 || getHeight() == 0) return;
                    int sourceWidth = getDrawable().getIntrinsicWidth();
                    int sourceHeight = getDrawable().getIntrinsicHeight();
                    float scale = Math.max((float) getWidth() / sourceWidth, (float) getHeight() / sourceHeight);
                    crop.setScale(scale, scale);
                    crop.postTranslate((getWidth() - sourceWidth * scale) / 2f, 0f);
                    setImageMatrix(crop);
                }
            };
            image.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            image.setScaleType(ImageView.ScaleType.MATRIX);
            panel.addView(image, new FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT));

            placeholder = new Glyph(getContext(), "search", palette.accent());
            placeholder.setBackground(shape(palette.tint(), 18, 0));
            placeholder.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            panel.addView(placeholder, new FrameLayout.LayoutParams(dp(54), dp(54), Gravity.CENTER));

            pin = new Glyph(getContext(), "pin", palette.accent());
            pin.setBackground(shape(palette.surface(), 10, palette.line()));
            pin.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            FrameLayout.LayoutParams pinParams = new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.TOP | Gravity.START);
            pinParams.topMargin = dp(7);
            pinParams.setMarginStart(dp(7));
            panel.addView(pin, pinParams);

            LinearLayout header = new LinearLayout(getContext());
            header.setGravity(Gravity.CENTER_VERTICAL);
            header.setPaddingRelative(dp(9), dp(2), 0, dp(2));
            header.setMinimumHeight(dp(48));
            LinearLayout labels = new LinearLayout(getContext());
            labels.setOrientation(VERTICAL);
            title = text(palette.ink(), 14, true);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            host = text(palette.muted(), 11, false);
            host.setSingleLine(true);
            host.setEllipsize(TextUtils.TruncateAt.END);
            title.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            host.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            labels.addView(title, MATCH_PARENT, WRAP_CONTENT);
            labels.addView(host, MATCH_PARENT, WRAP_CONTENT);
            header.addView(labels, new LinearLayout.LayoutParams(0, WRAP_CONTENT, 1));
            close = icon("close", R.string.close_tab, palette.muted());
            close.setOnClickListener(view -> {
                if (tab != null) actions.close(TabGridView.this, tab);
            });
            header.addView(close, dp(48), dp(48));
            addView(header, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));

            more = icon("more", R.string.tab_menu, palette.muted());
            more.setBackground(new RippleDrawable(ColorStateList.valueOf(palette.ripple()),
                    null, shape(Color.WHITE, 15, 0)));
            more.setOnClickListener(view -> {
                if (tab != null) actions.menu(TabGridView.this, tab, view);
            });
            View moreBase = new View(getContext());
            moreBase.setBackground(shape(palette.surface(), 10, palette.line()));
            FrameLayout.LayoutParams base = new FrameLayout.LayoutParams(dp(30), dp(30), Gravity.BOTTOM | Gravity.END);
            base.bottomMargin = dp(9);
            base.setMarginEnd(dp(9));
            panel.addView(moreBase, base);
            panel.addView(more, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.BOTTOM | Gravity.END));
            addView(panel, new LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT));
            setOnLongClickListener(view -> {
                if (tab == null) return false;
                actions.menu(TabGridView.this, tab, more);
                return true;
            });
        }

        void bind(Tile tile) {
            if (tab != tile.tab) preview.setAlpha(1f);
            tab = tile.tab;
            preview.setTag(tab);
            bindSelection(tile.selected);

            String displayTitle = tile.title;
            String displayHost = tile.host;
            title.setText(displayTitle);
            host.setText(displayHost);
            host.setVisibility(displayHost.isEmpty() ? GONE : VISIBLE);
            CharSequence description = displayHost.isEmpty() || displayTitle.equals(displayHost)
                    ? displayTitle : displayTitle + ", " + displayHost;
            if (tile.pinned) description = getContext().getString(R.string.tab_grid_pinned, description);
            setContentDescription(description);

            bindPreview(tab);
            placeholder.setShape(tab.privateTab ? "private" : tile.url.isEmpty() ? "search" : "browsing");
            pin.setVisibility(tile.pinned ? VISIBLE : GONE);
            if (preview.getBackground() == null || privatePreviewStyle != tab.privateTab) {
                privatePreviewStyle = tab.privateTab;
                GradientDrawable backdrop = privatePreviewStyle
                        ? shape(palette.field(), 15, 0)
                        : new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                                new int[]{palette.field(), palette.surface()});
                backdrop.setCornerRadius(dp(15));
                preview.setBackground(backdrop);
            }
        }

        void bindSelection(boolean selected) {
            if (getBackground() != null && isSelected() == selected) return;
            setSelected(selected);
            setBackground(ripple(selected ? palette.tint() : palette.surface(), 17,
                    selected ? palette.accent() : palette.line(), 1));
        }

        void bindPreview(BrowserData.Tab tab) {
            Bitmap bitmap = previews.get(tab);
            image.setImageBitmap(bitmap);
            image.setVisibility(bitmap != null ? VISIBLE : INVISIBLE);
            placeholder.setVisibility(bitmap == null ? VISIBLE : GONE);
        }

        void clear() {
            tab = null;
            preview.setTag(null);
            preview.setAlpha(1f);
            image.setImageDrawable(null);
            setContentDescription(null);
            title.setText(null);
            host.setText(null);
        }
    }

    private Tile tileFor(BrowserData.Tab tab, boolean selected) {
        String host = hostFor(tab.url);
        return new Tile(tab, titleFor(tab, host), tab.url, host, tab.pinned, selected);
    }

    private String titleFor(BrowserData.Tab tab, String host) {
        if (!TextUtils.isEmpty(tab.title)) return tab.title;
        return host.isEmpty() ? getContext().getString(tab.privateTab ? R.string.private_tab : R.string.new_tab) : host;
    }

    private static String hostFor(String url) {
        if (TextUtils.isEmpty(url)) return "";
        String host = Uri.parse(url).getHost();
        return host == null ? "" : host;
    }

    private TextView text(int color, int size, boolean medium) {
        TextView view = new TextView(getContext());
        view.setTextColor(color);
        view.setTextSize(size);
        if (medium) view.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return view;
    }

    private Glyph icon(String shape, int label, int tint) {
        Glyph view = new Glyph(getContext(), shape, tint);
        view.setContentDescription(getContext().getString(label));
        view.setFocusable(true);
        view.setBackground(ripple(Color.TRANSPARENT, 15, 0, 0));
        MotionUi.press(view);
        return view;
    }

    private RippleDrawable ripple(int fill, int radius, int stroke, int strokeWidth) {
        GradientDrawable content = shape(fill, radius, 0);
        if (strokeWidth != 0) content.setStroke(dp(strokeWidth), stroke);
        return new RippleDrawable(ColorStateList.valueOf(palette.ripple()), content,
                shape(Color.WHITE, radius, 0));
    }

    private GradientDrawable shape(int color, int radius, int stroke) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(dp(radius));
        if (stroke != 0) drawable.setStroke(dp(1), stroke);
        return drawable;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
