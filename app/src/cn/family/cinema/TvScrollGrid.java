package cn.family.cinema;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.graphics.drawable.ColorDrawable;
import android.view.*;
import android.widget.*;

/** Native adapter-backed grid: DPAD scrolls naturally; only visible cells are inflated. */
final class TvScrollGrid extends GridView {
    interface Cells {
        View create(int index) throws Exception;
        void activate(int index);
        default void selected(int index,View cell){}
        default void stop(){}
    }
    private final Cells cells;private final int minimumHeight;private final boolean fitTwoRows;
    private int cellHeight;private boolean scrolling;
    private boolean strongFocus;
    private final android.graphics.Paint ring=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
    void useStrongFocus(){
        strongFocus=true;setSelector(new ColorDrawable(Color.TRANSPARENT));
        ring.setStyle(android.graphics.Paint.Style.STROKE);ring.setStrokeWidth(dp(5));
    }
    @Override protected void dispatchDraw(android.graphics.Canvas canvas){
        super.dispatchDraw(canvas);
        View active=getSelectedView();
        if(!strongFocus||!hasFocus()||active==null)return;
        int w=dp(3);
        ring.setColor(0xff60431b);
        canvas.drawRoundRect(active.getLeft()+w,active.getTop()+w,active.getRight()-w,active.getBottom()-w,dp(17),dp(17),ring);
        ring.setColor(0xffffc454);ring.setStrokeWidth(dp(4));
        canvas.drawRoundRect(active.getLeft()+w,active.getTop()+w,active.getRight()-w,active.getBottom()-w,dp(17),dp(17),ring);
        ring.setStrokeWidth(dp(6));
    }
    TvScrollGrid(Context context,int count,int columns,int height,boolean twoRows,Cells cells){
        super(context);this.cells=cells;minimumHeight=height;cellHeight=height;fitTwoRows=twoRows;
        setNumColumns(columns);setStretchMode(STRETCH_COLUMN_WIDTH);setHorizontalSpacing(dp(12));setVerticalSpacing(dp(12));setPadding(dp(3),dp(3),dp(3),dp(3));setClipToPadding(true);
        setVerticalScrollBarEnabled(true);setScrollBarStyle(SCROLLBARS_INSIDE_OVERLAY);setSmoothScrollbarEnabled(true);setCacheColorHint(Color.TRANSPARENT);setDrawSelectorOnTop(true);setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
        GradientDrawable border=new GradientDrawable();border.setColor(Color.TRANSPARENT);border.setCornerRadius(dp(18));border.setStroke(dp(3),0xffffc454);StateListDrawable selector=new StateListDrawable();selector.addState(new int[]{android.R.attr.state_focused},border);selector.addState(new int[]{android.R.attr.state_pressed},border);selector.addState(new int[]{},new ColorDrawable(Color.TRANSPARENT));setSelector(selector);
        setAdapter(new BaseAdapter(){
            public int getCount(){return count;}public Object getItem(int p){return p;}public long getItemId(int p){return p;}
            public View getView(int p,View reuse,ViewGroup parent){
                View cell;try{cell=cells.create(p);}catch(Exception e){TextView unavailable=new TextView(context);unavailable.setText("暂时无法显示，请返回重试");cell=unavailable;}
                cell.setFocusable(false);cell.setClickable(false);if(cell instanceof ViewGroup)((ViewGroup)cell).setDescendantFocusability(FOCUS_BLOCK_DESCENDANTS);
                cell.setLayoutParams(new AbsListView.LayoutParams(-1,cellHeight));return cell;
            }
        });
        setOnItemClickListener((parent,view,position,id)->cells.activate(position));
        setOnItemSelectedListener(new OnItemSelectedListener(){public void onItemSelected(AdapterView<?> parent,View view,int p,long id){notifySelection();}public void onNothingSelected(AdapterView<?> parent){cells.stop();}});
        setOnScrollListener(new OnScrollListener(){public void onScrollStateChanged(AbsListView view,int state){scrolling=state!=SCROLL_STATE_IDLE;cells.stop();if(!scrolling)notifySelection();}public void onScroll(AbsListView view,int first,int visible,int total){}});
    }
    private void notifySelection(){cells.stop();if(hasFocus()&&!scrolling&&getSelectedItemPosition()>=0&&getSelectedView()!=null)cells.selected(getSelectedItemPosition(),getSelectedView());}
    @Override protected void onFocusChanged(boolean gain,int direction,Rect previous){super.onFocusChanged(gain,direction,previous);if(gain)post(this::notifySelection);else cells.stop();}
    @Override protected void onDetachedFromWindow(){cells.stop();super.onDetachedFromWindow();}
    @Override protected void onMeasure(int width,int height){int available=MeasureSpec.getSize(height);cellHeight=fitTwoRows?Math.max(minimumHeight,(available-getPaddingTop()-getPaddingBottom()-dp(12))/2):minimumHeight;super.onMeasure(width,height);}
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
}
