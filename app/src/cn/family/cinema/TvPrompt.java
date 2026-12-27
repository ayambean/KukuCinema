package cn.family.cinema;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.util.SparseArray;
import android.view.View;
import android.widget.Button;
import java.util.ArrayList;
import java.util.List;

/** A dismissible TV dialog with one focus target and explicit actions in reading order. */
final class TvPrompt extends AlertDialog {
    final TvNotice card;
    private final List<Button> buttons=new ArrayList<>();
    private final SparseArray<Button> roles=new SparseArray<>();
    private View initial;

    TvPrompt(Activity host,boolean dark,TvNotice.Icon icon,String title,String message){
        super(host,dark?android.R.style.Theme_Material_Dialog_Alert:android.R.style.Theme_Material_Light_Dialog_Alert);
        card=new TvNotice(host,dark,icon,title,message);
        setOwnerActivity(host);
    }
    TvPrompt action(int which,String label,Runnable accepted){
        String role=which==BUTTON_POSITIVE?"positive":which==BUTTON_NEGATIVE?"negative":"neutral";
        Button button=card.action(label,"notice-"+role,()->{
            if(!isShowing())return;
            dismiss();
            if(accepted!=null)accepted.run();
        });
        roles.put(which,button);
        buttons.add(button);
        return this;
    }
    TvPrompt prefer(View view){initial=view;return this;}
    @Override public Button getButton(int which){return roles.get(which);}
    @Override protected void onCreate(Bundle savedInstanceState){
        card.actions(initial==null?buttons.get(0):initial,buttons.toArray(new Button[0]));
        setView(card.scrollable(),0,0,0,0);
        super.onCreate(savedInstanceState);
        card.style(this);
    }
    @Override public void show(){
        super.show();
        card.focusAction();
    }
}
