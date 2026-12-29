package ru.gosha.akvilontv;

import android.app.*;
import android.os.*;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import com.google.zxing.*;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;

/** Non-exported. MainActivity supplies HTTPS base from trusted signed build/config, never user QR. */
public final class RelayPairingTvActivity extends Activity {
    private volatile RelayPairingSession session;
    private volatile RelayPairingHttp http;
    private volatile boolean ended;private PairingDestination destination;
    private LocalPairingCore.Pending pending;
    private final Handler timer=new Handler(Looper.getMainLooper());
    private LinearLayout box;
    private Button close;private LinearLayout actions;
    private Runnable expire=()->{if(!ended){cancelTransfer();showResult("QR истёк. Открой настройку заново.",false);}};
    @Override public void onCreate(Bundle b){
        super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        box=new LinearLayout(this);box.setOrientation(LinearLayout.VERTICAL);box.setGravity(Gravity.CENTER);box.setPadding(24,16,24,16);box.setBackgroundColor(Color.BLACK);
        setContentView(box);showMessage("Подключить с телефона","Готовлю одноразовый QR…","Отмена");
        final String trustedBase=getIntent().getStringExtra("relayBase");String requested=getIntent().getStringExtra("profileSlot");try{destination=new PairingDestination(requested);}catch(IllegalArgumentException bad){showResult("Не выбран профиль для сохранения.",false);return;}
        new Thread(()->{
            try{
                RelayPairingSession s=new RelayPairingSession(trustedBase,SystemClock::elapsedRealtime);session=s;
                RelayPairingHttp api=new RelayPairingHttp(s);http=api;
                if(ended){api.close();s.clear();return;}
                api.open(); // reserve opaque ticket before exposing QR
                if(ended){api.close();api.cancelBestEffort();s.clear();return;}
                int qrSide=(int)Math.min(getResources().getDisplayMetrics().heightPixels*0.56,680);Bitmap qr=render(s.qrUrl(),qrSide);
                runOnUiThread(()->{
                    if(ended||isFinishing())return;
                    showMessage("Подключить с телефона","Отсканируй QR обычной камерой телефона. В открывшейся HTTPS-странице вставь свою строку inHome. Сервер не видит строку.", "Отмена");
                    ImageView image=new ImageView(this);image.setImageBitmap(qr);image.setContentDescription("Одноразовый QR защищённого подключения");
                    int side=qrSide;
                    box.addView(image,2,new LinearLayout.LayoutParams(side,side));
                    Button manual=actionButton("Ввести вручную",false);manual.setOnClickListener(v->{setResult(RESULT_FIRST_USER);finish();});actions.addView(manual);close.requestFocus();
                    timer.postDelayed(expire,LocalPairingCore.TTL_MS);
                });
                while(!ended&&!s.expired()){
                    byte[] frame=api.take();if(frame==null){Thread.sleep(1000);continue;}
                    try{
                        LocalPairingCore.Pending p=s.accept(frame);
                        runOnUiThread(()->{if(ended||isFinishing()){p.clear();return;}pending=p;showConfirmation(p.code);});
                        return;
                    }finally{LocalPairingCore.wipe(frame);}
                }
                runOnUiThread(()->{if(!ended){cancelTransfer();showResult("QR истёк. Открой настройку заново.",false);}});
            }catch(Exception e){runOnUiThread(()->{if(!ended){cancelTransfer();showResult("Защищённое подключение не состоялось. Открой новый QR.",false);}});}
        },"one-use-https-pair").start();
    }
    private Bitmap render(String text,int side)throws Exception{
        EnumMap<EncodeHintType,Object> hints=new EnumMap<>(EncodeHintType.class);hints.put(EncodeHintType.ERROR_CORRECTION,ErrorCorrectionLevel.M);hints.put(EncodeHintType.MARGIN,4);
        BitMatrix m=new QRCodeWriter().encode(text,BarcodeFormat.QR_CODE,side,side,hints);
        int[] pixels=new int[m.getWidth()*m.getHeight()];int i=0;
        for(int y=0;y<m.getHeight();y++)for(int x=0;x<m.getWidth();x++)pixels[i++]=m.get(x,y)?Color.BLACK:Color.WHITE;
        return Bitmap.createBitmap(pixels,m.getWidth(),m.getHeight(),Bitmap.Config.ARGB_8888);
    }
    private Button actionButton(String label,boolean primary){
        Button b=new Button(this);b.setText(label);b.setAllCaps(false);b.setTextColor(Color.WHITE);b.setTextSize(17);b.setSingleLine(true);b.setMinWidth(0);b.setMinimumWidth(0);b.setPadding(28,12,28,12);
        android.graphics.drawable.GradientDrawable normal=new android.graphics.drawable.GradientDrawable();normal.setColor(primary?0xff176440:0xff263544);normal.setCornerRadius(14);normal.setStroke(2,0xff546879);
        android.graphics.drawable.GradientDrawable focused=new android.graphics.drawable.GradientDrawable();focused.setColor(primary?0xff218653:0xff31536e);focused.setCornerRadius(14);focused.setStroke(4,Color.WHITE);
        android.graphics.drawable.StateListDrawable selector=new android.graphics.drawable.StateListDrawable();selector.addState(new int[]{android.R.attr.state_focused},focused);selector.addState(new int[]{},normal);b.setBackground(selector);b.setFocusable(true);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-2,64);lp.setMargins(12,8,12,8);b.setLayoutParams(lp);return b;
    }
    private void showMessage(String title,String detail,String cancel){
        box.removeAllViews();TextView t=new TextView(this);t.setText(title);t.setTextColor(Color.WHITE);t.setGravity(Gravity.CENTER);t.setTextSize(25);box.addView(t);
        TextView message=new TextView(this);message.setText(detail);message.setTextSize(17);message.setTextColor(Color.WHITE);message.setGravity(Gravity.CENTER);message.setPadding(8,12,8,12);box.addView(message);
        actions=new LinearLayout(this);actions.setOrientation(LinearLayout.HORIZONTAL);actions.setGravity(Gravity.CENTER);box.addView(actions,new LinearLayout.LayoutParams(-1,-2));close=actionButton(cancel,false);close.setOnClickListener(v->finish());actions.addView(close);close.requestFocus();
    }
    private void showConfirmation(String code){
        if(destination==null){showResult("Не выбран профиль.",false);return;}
        showMessage("Сверь код с телефоном",code+"\n"+("Подключение "+destination.confirmationLabel()+". Остальные останутся сохранены."),"Отмена");
        Button save=actionButton("Код совпадает — сохранить",true);save.setOnClickListener(v->{save.setEnabled(false);confirm();});actions.addView(save);save.requestFocus();
    }
    private void confirm(){
        byte[] raw=null;boolean ok=false;String message="Строка не принята; проверь CLEVERB. SB2 пока не поддерживается.";
        try{
            if(ended||pending==null||destination==null)throw new LocalPairingCore.PairingException();
            raw=pending.takeForConfirmedSave();
            PairingDestination.Result rs=destination.commit(true,raw,(slot,parsed)->ProfileStore.saveConfirmed(this,slot.id,parsed)?PairingDestination.Result.SAVED:PairingDestination.Result.BLOCKED);
            ok=rs==PairingDestination.Result.SAVED;raw=null;
            if(ok)message="Подключение зашифровано и сохранено на телевизоре.";
            else if(rs==PairingDestination.Result.BLOCKED)message="Профиль не принят локальным хранилищем. Остальные подключения сохранены.";
        }catch(Exception e){}finally{LocalPairingCore.wipe(raw);cancelTransfer();}
        showResult(message,ok);
    }
    private void showResult(String text,boolean ok){showMessage(ok?"Готово":"Подключение не выполнено",text,"Закрыть");if(ok)setResult(RESULT_OK);}
    private synchronized void cancelTransfer(){
        if(ended)return;ended=true;timer.removeCallbacks(expire);if(destination!=null)destination.cancel();
        if(pending!=null){pending.clear();pending=null;}RelayPairingSession s=session;if(s!=null)s.clear();
        RelayPairingHttp api=http;
        if(api!=null){api.close();new Thread(api::cancelBestEffort,"cancel-opaque-ticket").start();}
    }
    @Override protected void onPause(){super.onPause();cancelTransfer();if(!isFinishing())finish();}
    @Override protected void onDestroy(){cancelTransfer();super.onDestroy();}
}
