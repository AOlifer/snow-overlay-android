package ru.sugroby.p0;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/** Local P0 console; home gestures always belong to the launcher. */
public final class MainActivity extends Activity {
    private TextView status, report, updateStatus;
    private Switch overlayToggle;
    private Button installButton, updateButton;
    private UpdateManager updater;
    private boolean binding;
    private final DiagnosticRepository.Listener diagnosticListener = value -> runOnUiThread(this::refresh);
    private final UpdateManager.Listener updateListener = new UpdateManager.Listener() {
        @Override public void onStatus(String message) { updateStatus.setText(message); updateButton.setEnabled(!updater.isBusy()); }
        @Override public void onAvailable(UpdateManager.Release release) {
            updateButton.setEnabled(true);
            new AlertDialog.Builder(MainActivity.this).setTitle("Доступна " + release.label())
                    .setMessage("Скачать диагностический APK с GitHub? Установка потребует подтверждения Android.")
                    .setNegativeButton("Позже",null)
                    .setPositiveButton("Скачать",(d,w)->updater.download(release)).show();
        }
        @Override public void onUpToDate() { updateStatus.setText("Установлена актуальная P0-сборка."); updateButton.setEnabled(true); }
        @Override public void onDownloaded(UpdateManager.Release release) {
            updateStatus.setText("Скачана " + release.label() + ". Проверены размер, SHA-256 и подпись.");
            installButton.setVisibility(View.VISIBLE); updateButton.setEnabled(true);
        }
        @Override public void onError(String message) { updateStatus.setText(message); updateButton.setEnabled(true); }
    };

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        updater=new UpdateManager(getApplicationContext());
        ScrollView scroll=new ScrollView(this); scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.rgb(241,245,249));
        LinearLayout body=new LinearLayout(this); body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20),dp(20),dp(20),dp(20)); scroll.addView(body);
        scroll.setOnApplyWindowInsetsListener((view,insets)->{
            if(Build.VERSION.SDK_INT>=30) {
                android.graphics.Insets bars=insets.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout());
                view.setPadding(bars.left,bars.top,bars.right,bars.bottom);
            } else view.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            return insets;
        });
        setContentView(scroll);
        text(body,"Сугробы P0",28,true);
        text(body,"Диагностика рабочего стола",17,false);
        text(body,"Сборка "+BuildConfig.VERSION_NAME+" · "+BuildConfig.SOURCE_SHA,12,false);

        LinearLayout console=card(body);
        status=text(console,"Служба не подключена",17,true);
        text(console,"Исследовательский прототип. Прямоугольник — узел доступности, линия — предполагаемая опора. Точность и совместимость ещё проверяются.",14,false);
        button(console,"1  Подключить службу",this::showDisclosure);
        overlayToggle=new Switch(this);overlayToggle.setText("2  Показывать прямоугольники и опоры");
        overlayToggle.setTextSize(15);overlayToggle.setPadding(0,dp(12),0,dp(12));console.addView(overlayToggle);
        overlayToggle.setOnCheckedChangeListener((b,checked)->{
            if(binding)return;
            if(!P0Preferences.read(this).consentAccepted){refresh();showDisclosure();return;}
            P0Preferences.setEnabled(this,checked);refresh();
        });
        button(console,"3  Перейти на рабочий стол",()->startActivity(new Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)));
        button(console,"Скрыть слой",()->{P0Preferences.setEnabled(this,false);refresh();});
        button(console,"Системные настройки доступа",this::openAccessibilitySettings);
        button(console,"Отозвать согласие в приложении",()->{
            P0Preferences.revokeConsent(this);refresh();
            new AlertDialog.Builder(this).setMessage("Диагностика остановлена. Для отключения системного доступа выключите службу в настройках специальных возможностей.")
                    .setPositiveButton("Настройки",(d,w)->openAccessibilitySettings()).setNegativeButton("Закрыть",null).show();
        });
        LinearLayout calibration=card(body);text(calibration,"Поправки опор",19,true);
        text(calibration,"Общие значения для проверки геометрии. Они не подтверждают правильное распознавание сцены. Подходящий виджет определяется только как кандидат.",14,false);
        P0Preferences.Settings values=P0Preferences.read(this);
        addSlider(calibration,"Размер иконки",16,120,values.iconSizeDp,0);
        addSlider(calibration,"Отступ опоры по краям",0,40,values.horizontalInsetDp,1);
        addSlider(calibration,"Сдвиг опоры вниз",-48,96,values.verticalOffsetDp,2);

        LinearLayout diagnostics=card(body);text(diagnostics,"Отчёт для проверки",19,true);
        text(diagnostics,"На рабочем столе проверьте тап, свайп, удержание, папку и виджет. Слой должен исчезать при смене сцены. Вернитесь сюда и скопируйте отчёт. Если опор нет, структурные ID помогут уточнить адаптер.",14,false);
        button(diagnostics,"Скопировать отчёт",()->{
            ClipboardManager clipboard=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
            clipboard.setPrimaryClip(ClipData.newPlainText("Сугробы P0",fullReport()));
            android.widget.Toast.makeText(this,"Отчёт скопирован",android.widget.Toast.LENGTH_SHORT).show();
        });
        report=text(diagnostics,"",12,false);report.setTextIsSelectable(true);
        LinearLayout updates=card(body);text(updates,"Тестовые обновления",19,true);
        updateStatus=text(updates,"Проверка по кнопке. Обращаемся только к GitHub; диагностические данные не отправляются.",14,false);
        updateButton=button(updates,"Проверить обновления",()->{updateButton.setEnabled(false);updater.check();});
        installButton=button(updates,"Установить скачанное обновление",()->updater.install(this));
        installButton.setVisibility(View.GONE);
        text(body,"Работаем с текущим лаунчером. Роль домашнего экрана не запрашивается. Снега в этой сборке нет.",13,false);
        refresh();
    }
    private void showDisclosure() {
        new AlertDialog.Builder(this).setTitle("Доступ для диагностики P0")
                .setMessage("Служба специальных возможностей получает структуру, идентификаторы и прямоугольники элементов вашего лаунчера, а также минимальные признаки смены окон, чтобы скрывать слой вне рабочего стола.\n\nТексты приложений и уведомлений не читаются. Снимки экрана не делаются, касания не перехватываются и не воспроизводятся. Диагностика обрабатывается локально; отчёт передаёте только вы через кнопку копирования. Сеть используется отдельно для обновлений с GitHub.\n\nAndroid предоставляет службе широкий доступ. Включайте её только если согласны с описанным использованием. Доступ можно выключить в системных настройках.")
                .setNegativeButton("Не включать",null)
                .setPositiveButton("Согласен, открыть настройки",(d,w)->{P0Preferences.acceptConsent(this);openAccessibilitySettings();}).show();
    }
    private void openAccessibilitySettings(){startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));}
    private String fullReport(){
        return "Сугробы P0 "+BuildConfig.VERSION_NAME+" ("+BuildConfig.VERSION_CODE+")\nSHA: "+BuildConfig.SOURCE_SHA
                +"\nУстройство: "+Build.MANUFACTURER+" "+Build.MODEL
                +"\nAndroid: "+Build.VERSION.RELEASE+"; API "+Build.VERSION.SDK_INT
                +"\nСборка ОС: "+Build.DISPLAY+"\n\n"+DiagnosticRepository.latest().toReport();
    }
    private void refresh(){
        if(status==null)return;DiagnosticRepository.Snapshot snapshot=DiagnosticRepository.latest();
        status.setText((snapshot.overlayVisible?"Слой показан":"Слой скрыт")+"\n"+snapshot.reason);
        binding=true;overlayToggle.setChecked(P0Preferences.read(this).enabled);binding=false;
        report.setText(fullReport());
    }
    @Override protected void onStart(){
        super.onStart();updater.setListener(updateListener);DiagnosticRepository.addListener(diagnosticListener);refresh();
        installButton.setVisibility(updater.hasDownloadedUpdate()?View.VISIBLE:View.GONE);updateButton.setEnabled(!updater.isBusy());
    }
    @Override protected void onStop(){DiagnosticRepository.removeListener(diagnosticListener);updater.clearListener();super.onStop();}
    @Override protected void onDestroy(){updater.close();super.onDestroy();}
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private LinearLayout card(LinearLayout parent){
        LinearLayout result=new LinearLayout(this);result.setOrientation(LinearLayout.VERTICAL);result.setPadding(dp(16),dp(16),dp(16),dp(16));
        GradientDrawable bg=new GradientDrawable();bg.setColor(Color.WHITE);bg.setCornerRadius(dp(16));result.setBackground(bg);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(16);parent.addView(result,lp);return result;
    }
    private TextView text(LinearLayout parent,String value,int size,boolean bold){
        TextView view=new TextView(this);view.setText(value);view.setTextSize(size);view.setTextColor(Color.rgb(20,40,55));view.setLineSpacing(dp(2),1);
        view.setPadding(0,0,0,dp(8));if(bold)view.setTypeface(null,Typeface.BOLD);parent.addView(view);return view;
    }
    private Button button(LinearLayout parent,String label,Runnable action){
        Button button=new Button(this);button.setText(label);button.setAllCaps(false);button.setMinHeight(dp(48));
        parent.addView(button,new LinearLayout.LayoutParams(-1,-2));button.setOnClickListener(v->action.run());return button;
    }
    private void addSlider(LinearLayout parent,String label,int min,int max,int value,int field){
        TextView title=text(parent,label+": "+value+" dp",14,false);
        SeekBar slider=new SeekBar(this);slider.setMax(max-min);slider.setProgress(value-min);slider.setContentDescription(label);
        parent.addView(slider,new LinearLayout.LayoutParams(-1,dp(48)));
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            @Override public void onProgressChanged(SeekBar s,int progress,boolean user){title.setText(label+": "+(min+progress)+" dp");}
            @Override public void onStartTrackingTouch(SeekBar s){}
            @Override public void onStopTrackingTouch(SeekBar s){
                P0Preferences.Settings v=P0Preferences.read(MainActivity.this);int next=min+s.getProgress();
                P0Preferences.setCalibration(MainActivity.this,field==1?next:v.horizontalInsetDp,field==2?next:v.verticalOffsetDp,field==0?next:v.iconSizeDp);
            }
        });
    }
}
