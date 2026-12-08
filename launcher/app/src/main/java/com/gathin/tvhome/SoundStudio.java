package com.gathin.tvhome;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.media.audiofx.Equalizer;
import android.media.audiofx.AudioEffect;
import android.media.audiofx.BassBoost;
import android.media.audiofx.Virtualizer;
import android.media.audiofx.LoudnessEnhancer;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.ScrollView;
import java.util.Locale;

/** Static controls only: no timer, no visualizer, no screen recording, no forced routing. */
final class SoundStudio extends LinearLayout {
    static final String[] PRESETS={"Standard","Movie","Game","Music","Cinema","Clear Voice","Bass Boost","Night Mode","Custom"};
    private static final int[][] CURVES={{0,0,0,0,0},{3,1,2,3,1},{-2,-1,2,4,2},{3,1,0,1,3},{4,2,1,3,2},{-3,-1,3,4,1},{5,3,0,0,0},{-4,-2,2,1,-2}};
    private static final int[] REF={60,230,910,3600,14000};
    private static Equalizer eq;
    private static BassBoost bass;
    private static Virtualizer surround;
    private static LoudnessEnhancer loud;
    private static int[] hz=REF.clone();
    private static int low=-600,high=600;
    private static String result="Off";
    private final SharedPreferences prefs;
    private final TextView title,status;
    private final LinearLayout bands,choices;
    private final Button enable;
    private final Button[] enhancements=new Button[3];
    private final String[] flags={"bass","surround","loud"};
    private final String[] names={"Bass Boost","Virtual Surround","Loudness Enhancer"};
    private final float density;

    private static SharedPreferences preferences(Context c){return c.getSharedPreferences("asynan_sound_v22",Context.MODE_PRIVATE);}
    private static int preset(SharedPreferences p){return Math.max(0,Math.min(8,p.getInt("preset",0)));}
    static void restore(Context c){if(preferences(c).getBoolean("enabled",false) && eq==null) apply(c);}
    private static int clamp(int n){return Math.max(low,Math.min(high,n));}
    private static int level(SharedPreferences p,int index){
        int k=preset(p);
        if(k==8)return clamp(p.getInt("custom_"+hz[index],0));
        int f=hz[index]; int[] v=CURVES[k];
        if(f<=REF[0])return clamp(v[0]*100);
        for(int j=1;j<REF.length;j++)if(f<=REF[j]){
            double t=Math.log((double)f/REF[j-1])/Math.log((double)REF[j]/REF[j-1]);
            return clamp((int)Math.round(100*(v[j-1]+t*(v[j]-v[j-1]))));
        }
        return clamp(v[v.length-1]*100);
    }
    private static void release(AudioEffect effect){
        if(effect!=null){try{if(effect.hasControl())effect.setEnabled(false);}catch(RuntimeException ignored){}try{effect.release();}catch(RuntimeException ignored){}}
    }
    private static void clear(){release(bass);release(surround);release(loud);release(eq);bass=null;surround=null;loud=null;eq=null;}
    private static void apply(Context c){
        SharedPreferences p=preferences(c);
        if(!p.getBoolean("enabled",false)){clear();result="Off · original audio";return;}
        try{
            if(eq==null)eq=new Equalizer(0,0);
            if(!eq.hasControl())throw new IllegalStateException("No effect control");
            short n=eq.getNumberOfBands();
            if(n<1||n>32)throw new IllegalStateException("Invalid band count");
            short[] range=eq.getBandLevelRange();low=range[0];high=range[1];
            hz=new int[n];for(short i=0;i<n;i++)hz[i]=Math.max(1,eq.getCenterFreq(i)/1000);
            for(short i=0;i<n;i++)eq.setBandLevel(i,(short)level(p,i));
            if(eq.setEnabled(true)!=AudioEffect.SUCCESS||!eq.getEnabled())throw new IllegalStateException("Enable rejected");
            result="Effect enabled · session 0 (playback not verified)";
        }catch(RuntimeException e){clear();result="Unavailable · original audio retained";return;}
        String unsupported="";
        try{if(p.getBoolean("bass",false)){if(bass==null)bass=new BassBoost(0,0);if(!bass.hasControl())throw new IllegalStateException();if(bass.getStrengthSupported())bass.setStrength((short)250);if(bass.setEnabled(true)!=AudioEffect.SUCCESS)throw new IllegalStateException();}else{release(bass);bass=null;}}
        catch(RuntimeException e){release(bass);bass=null;unsupported+=" Bass";}
        try{if(p.getBoolean("surround",false)){if(surround==null)surround=new Virtualizer(0,0);if(!surround.hasControl())throw new IllegalStateException();if(surround.getStrengthSupported())surround.setStrength((short)200);if(surround.setEnabled(true)!=AudioEffect.SUCCESS)throw new IllegalStateException();}else{release(surround);surround=null;}}
        catch(RuntimeException e){release(surround);surround=null;unsupported+=" Surround";}
        try{if(p.getBoolean("loud",false)){if(loud==null)loud=new LoudnessEnhancer(0);if(!loud.hasControl())throw new IllegalStateException();loud.setTargetGain(200);if(loud.setEnabled(true)!=AudioEffect.SUCCESS)throw new IllegalStateException();}else{release(loud);loud=null;}}
        catch(RuntimeException e){release(loud);loud=null;unsupported+=" Loudness";}
        if(!unsupported.isEmpty())result+=" · unavailable:"+unsupported;
    }
    SoundStudio(Context c){
        super(c);density=getResources().getDisplayMetrics().density;prefs=preferences(c);
        setOrientation(VERTICAL);
        enable=button("",()->{prefs.edit().putBoolean("enabled",!prefs.getBoolean("enabled",false)).apply();apply(c);refresh();});
        addView(enable,new LayoutParams(-1,px(38)));
        status=label("",11);addView(status);
        LinearLayout body=new LinearLayout(c);body.setOrientation(HORIZONTAL);addView(body,new LayoutParams(-1,-2));
        choices=new LinearLayout(c);choices.setOrientation(VERTICAL);body.addView(choices,new LayoutParams(px(124),-2));
        LinearLayout right=new LinearLayout(c);right.setOrientation(VERTICAL);right.setPadding(px(10),0,0,0);body.addView(right,new LayoutParams(0,-2,1));
        title=label("",16);right.addView(title);
        TextView hint=label("Custom: OK to edit, Up/Down to adjust, OK to finish.",11);right.addView(hint);
        android.widget.HorizontalScrollView scroll=new android.widget.HorizontalScrollView(c);
        scroll.setFillViewport(true);bands=new LinearLayout(c);bands.setOrientation(HORIZONTAL);scroll.addView(bands);
        right.addView(scroll,new LayoutParams(-1,px(150)));
        for(int i=0;i<3;i++){final int j=i;enhancements[i]=button("",()->{prefs.edit().putBoolean(flags[j],!prefs.getBoolean(flags[j],false)).apply();apply(c);refresh();});right.addView(enhancements[i],new LayoutParams(-1,px(36)));}
        Button reset=button("Reset Audio",()->{prefs.edit().clear().apply();apply(c);refresh();});right.addView(reset,new LayoutParams(-1,px(36)));
        TextView note=label("Audio settings save immediately. Restore when Home opens; DRM / passthrough may bypass EQ.",11);right.addView(note);
        for(int i=0;i<PRESETS.length;i++){final int j=i;Button b=button(PRESETS[i],()->{SharedPreferences.Editor e=prefs.edit().putInt("preset",j);if(j==2)e.putBoolean("bass",false).putBoolean("surround",false).putBoolean("loud",false);e.apply();apply(c);refresh();});choices.addView(b,new LayoutParams(-1,px(36)));}
        restore(c);refresh();
    }
    private int px(float v){return Math.round(v*density);}
    private TextView label(String s,int size){TextView t=new TextView(getContext());t.setText(s);t.setTextSize(size);t.setTextColor(Color.WHITE);t.setPadding(0,px(3),0,px(3));return t;}
    private void style(View v,boolean focus,boolean selected){
        GradientDrawable g=new GradientDrawable();g.setColor(focus?0xA12EC0D6:selected?0x775CA6CC:0x552B5F78);g.setCornerRadius(px(10));g.setStroke(px(1),focus?Color.WHITE:0x66AEEFFF);v.setBackground(g);
    }
    private Button button(String s,Runnable click){
        Button b=new Button(getContext());b.setText(s);b.setAllCaps(false);b.setTextSize(12);b.setTextColor(Color.WHITE);b.setMinHeight(0);b.setMinimumHeight(0);b.setPadding(px(3),0,px(3),0);b.setFocusable(true);style(b,false,false);b.setOnClickListener(v->click.run());b.setOnFocusChangeListener((v,f)->style(v,f,v.isSelected()));return b;
    }
    private void refresh(){
        boolean on=prefs.getBoolean("enabled",false);enable.setText(on?"Equalizer · ON (requested)":"Equalizer · OFF");
        status.setText(result);title.setText(PRESETS[preset(prefs)]+" · Graphic Equalizer");
        for(int i=0;i<choices.getChildCount();i++){Button b=(Button)choices.getChildAt(i);b.setSelected(i==preset(prefs));b.setText((b.isSelected()?"✓  ":"")+PRESETS[i]);style(b,b.hasFocus(),b.isSelected());}
        if(bands.getChildCount()!=hz.length){bands.removeAllViews();for(int i=0;i<hz.length;i++)bands.addView(new Band(i),new LayoutParams(px(48),-1,1));}
        for(int i=0;i<bands.getChildCount();i++){View b=bands.getChildAt(i);b.setContentDescription(hz[i]+" Hz, "+level(prefs,i)/100f+" dB");b.invalidate();}
        for(int i=0;i<3;i++)enhancements[i].setText(names[i]+" · "+(prefs.getBoolean(flags[i],false)?"ON requested":"OFF"));
    }
    private final class Band extends View{
        final int index;final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);boolean editing;
        Band(int i){super(SoundStudio.this.getContext());index=i;setFocusable(true);setClickable(true);setOnClickListener(v->{if(preset(prefs)==8){editing=!editing;invalidate();}});}
        @Override protected void onFocusChanged(boolean f,int direction,android.graphics.Rect previous){super.onFocusChanged(f,direction,previous);if(!f)editing=false;invalidate();}
        @Override public boolean onKeyDown(int key,KeyEvent event){
            if(key==KeyEvent.KEYCODE_BACK&&editing){editing=false;invalidate();return true;}
            if(editing && preset(prefs)==8&&(key==KeyEvent.KEYCODE_DPAD_UP||key==KeyEvent.KEYCODE_DPAD_DOWN)){
                prefs.edit().putInt("custom_"+hz[index],clamp(level(prefs,index)+(key==KeyEvent.KEYCODE_DPAD_UP?100:-100))).apply();
                apply(getContext());refresh();return true;
            }return super.onKeyDown(key,event);
        }
        @Override protected void onDraw(Canvas c){
            super.onDraw(c);if(index>=hz.length)return;
            float x=getWidth()/2f,top=px(16),bottom=getHeight()-px(34);
            float y=bottom-(bottom-top)*(level(prefs,index)-low)/Math.max(1f,high-low);
            float zero=bottom-(bottom-top)*(0-low)/Math.max(1f,high-low);
            paint.setColor(hasFocus()?0x664DA8CC:0x223B5670);c.drawRoundRect(px(2),px(2),getWidth()-px(2),getHeight()-px(2),px(9),px(9),paint);
            paint.setColor(0x557DD5EE);c.drawRoundRect(x-px(3),top,x+px(3),bottom,px(3),px(3),paint);
            paint.setColor(0xFF8FC7EB);c.drawRect(x-px(3),Math.min(zero,y),x+px(3),Math.max(zero,y),paint);
            paint.setColor(editing?0xFF6EF3FF:Color.WHITE);c.drawRoundRect(x-px(10),y-px(4),x+px(10),y+px(4),px(4),px(4),paint);
            paint.setTextAlign(Paint.Align.CENTER);paint.setTextSize(px(10));paint.setColor(Color.WHITE);
            String f=hz[index]>=1000?String.format(Locale.US,"%.1fk",hz[index]/1000f):String.valueOf(hz[index]);
            c.drawText(f,x,getHeight()-px(18),paint);c.drawText(String.format(Locale.US,"%+.1f",level(prefs,index)/100f),x,getHeight()-px(5),paint);
        }
    }
}
