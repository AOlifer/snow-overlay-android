package ru.sugroby.p0;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.ActivityNotFoundException;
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
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Local P0 console; home gestures always belong to the launcher. */
public final class MainActivity extends Activity {
    public static final String EXTRA_REFRESH_WIDGET_TARGETS="refresh_widget_targets";
    private TextView status, report, updateStatus;
    private Switch overlayToggle;
    private Button installButton, updateButton;
    private UpdateManager updater;
    private boolean binding;
    private LinearLayout dockControls, widgetEditor;
    private TextView widgetListStatus, widgetTargetTitle, widgetValidity;
    private Button widgetSelectButton, widgetSaveProfileButton, widgetResetButton;
    private Switch widgetEnabledToggle;
    private CalibrationUi.DpControl widgetLeft, widgetRight, widgetTop;
    private CalibrationUi.SupportPreview widgetPreview;
    private WidgetCalibrationBindings.Target selectedWidget;
    private final List<WidgetCalibrationBindings.Target> widgetTargets = new ArrayList<>();
    private Calibration.Widget widgetValues;
    private long widgetCapturedAt;
    private float widgetDensity = 1f;
    private boolean widgetBinding;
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
        buildCalibration(body);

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
        DiagnosticRepository.Snapshot snapshot=DiagnosticRepository.latest();
        P0Preferences.Settings values=P0Preferences.read(this);
        StringBuilder calibration=new StringBuilder("\nПлотность HOME: ").append(snapshot.density)
                .append("\nИконки (dp): размер=").append(values.iconSizeDp)
                .append("; отступ=").append(values.horizontalInsetDp)
                .append("; сдвиг=").append(values.verticalOffsetDp)
                .append("\nДок (dp): размер=").append(values.dock.sizeDp)
                .append("; отступ=").append(values.dock.insetDp)
                .append("; сдвиг=").append(values.dock.offsetDp);
        for(WidgetCalibrationBindings.Target target:snapshot.widgets){
            calibration.append("\nВиджет №").append(target.index)
                    .append("; привязка активна=").append(target.isActive())
                    .append("; сохраняется между запусками=").append(target.persistent);
            if(target.isActive()){
                Calibration.Widget widget=P0Preferences.readWidget(this,target);
                calibration.append("; линия включена=").append(widget.enabled)
                        .append("; слева/справа/сверху (dp)=").append(widget.leftInsetDp)
                        .append('/').append(widget.rightInsetDp).append('/').append(widget.topOffsetDp);
            }
        }
        return "Сугробы P0 "+BuildConfig.VERSION_NAME+" ("+BuildConfig.VERSION_CODE+")\nSHA: "+BuildConfig.SOURCE_SHA
                +"\nУстройство: "+Build.MANUFACTURER+" "+Build.MODEL
                +"\nAndroid: "+Build.VERSION.RELEASE+"; API "+Build.VERSION.SDK_INT
                +"\nСборка ОС: "+Build.DISPLAY+calibration+"\n\n"+snapshot.toReport();
    }
    private void refresh(){
        if(status==null)return;DiagnosticRepository.Snapshot snapshot=DiagnosticRepository.latest();
        status.setText((snapshot.overlayVisible?"Слой показан":"Слой скрыт")+"\n"+snapshot.reason);
        binding=true;overlayToggle.setChecked(P0Preferences.read(this).enabled);binding=false;
        report.setText(fullReport());
        refreshWidgetValidity();
    }
    @Override protected void onStart(){
        super.onStart();P0AccessibilityService.cancelWidgetEditorRequest();
        updater.setListener(updateListener);DiagnosticRepository.addListener(diagnosticListener);refresh();
        if(!consumeWidgetRefreshRequest()&&widgetTargets.isEmpty()) captureWidgets();
        installButton.setVisibility(updater.hasDownloadedUpdate()?View.VISIBLE:View.GONE);updateButton.setEnabled(!updater.isBusy());
    }
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);setIntent(intent);
        if(widgetEditor!=null)consumeWidgetRefreshRequest();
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
    private void buildCalibration(LinearLayout body){
        LinearLayout icons=card(body);
        text(icons,"Обычные иконки",19,true);
        text(icons,"Сохранённые поправки продолжают действовать. Для точного изменения используйте −1/+1 или нажмите на число.",14,false);
        P0Preferences.Settings values=P0Preferences.read(this);
        addIconControl(icons,"Размер иконки",16,120,values.iconSizeDp,0,false);
        addIconControl(icons,"Отступ опоры по краям",0,40,values.horizontalInsetDp,1,false);
        addIconControl(icons,"Сдвиг опоры вниз",-48,96,values.verticalOffsetDp,2,false);

        LinearLayout dock=card(body);
        text(dock,"Док",19,true);
        text(dock,"Поправки нижнего ряда независимы от остальных иконок и виджетов.",14,false);
        dockControls=new LinearLayout(this);dockControls.setOrientation(LinearLayout.VERTICAL);dock.addView(dockControls);
        rebuildDockControls();
        button(dock,"Сбросить док к значениям иконок",()->{
            P0Preferences.resetDockCalibration(this);rebuildDockControls();refresh();
        });

        LinearLayout widgets=card(body);
        text(widgets,"Опоры виджетов",19,true);
        text(widgets,"Откройте нужную страницу рабочего стола и вернитесь сюда. Выберите виджет по номеру на оранжевой рамке. Схема ниже показывает контейнер, без снимка экрана.",14,false);
        button(widgets,"Настроить другую страницу",this::requestWidgetEditorPage);
        widgetListStatus=text(widgets,"",14,false);
        button(widgets,"Обновить список с рабочего стола",this::captureWidgets);
        widgetSelectButton=button(widgets,"Выбрать виджет",this::chooseWidget);
        button(widgets,"Сохранённые профили поправок",this::showWidgetProfiles);
        widgetEditor=new LinearLayout(this);widgetEditor.setOrientation(LinearLayout.VERTICAL);widgets.addView(widgetEditor);
    }

    private void requestWidgetEditorPage(){
        new AlertDialog.Builder(this).setTitle("Выберите страницу рабочего стола")
                .setMessage("Сейчас откроется рабочий стол. За 8 секунд выберите нужную страницу и остановитесь на ней. Затем приложение попробует автоматически вернуться в редактор её виджетов.\n\nСлужба диагностики и показ слоя должны быть включены. Если вернуться раньше, запланированный возврат отменится.")
                .setNegativeButton("Отмена",null)
                .setPositiveButton("Открыть рабочий стол",(dialog,which)->{
                    if(!P0AccessibilityService.requestWidgetEditor()){
                        notice("Сначала включите службу диагностики и показ прямоугольников.");return;
                    }
                    try{
                        startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    }catch(ActivityNotFoundException|SecurityException error){
                        P0AccessibilityService.cancelWidgetEditorRequest();
                        notice("Не удалось открыть рабочий стол. Запланированный возврат отменён.");
                    }
                }).show();
    }

    private boolean consumeWidgetRefreshRequest(){
        Intent intent=getIntent();
        if(intent==null||!intent.getBooleanExtra(EXTRA_REFRESH_WIDGET_TARGETS,false))return false;
        intent.removeExtra(EXTRA_REFRESH_WIDGET_TARGETS);
        captureWidgets();return true;
    }

    private void addIconControl(LinearLayout parent,String label,int minimum,int maximum,int value,
            int field,boolean dock){
        parent.addView(new CalibrationUi.DpControl(this,label,minimum,maximum,value,next->{
            P0Preferences.Settings values=P0Preferences.read(this);
            if(dock){
                P0Preferences.setDockCalibration(this,field==1?next:values.dock.insetDp,
                        field==2?next:values.dock.offsetDp,field==0?next:values.dock.sizeDp);
            }else{
                P0Preferences.setCalibration(this,field==1?next:values.horizontalInsetDp,
                        field==2?next:values.verticalOffsetDp,field==0?next:values.iconSizeDp);
            }
            refresh();return true;
        },null));
    }

    private void rebuildDockControls(){
        dockControls.removeAllViews();
        Calibration.Icon values=P0Preferences.read(this).dock;
        addIconControl(dockControls,"Размер иконки в доке",16,120,values.sizeDp,0,true);
        addIconControl(dockControls,"Отступ опоры по краям",0,40,values.insetDp,1,true);
        addIconControl(dockControls,"Сдвиг опоры вниз",-48,96,values.offsetDp,2,true);
    }

    private void captureWidgets(){
        if(widgetEditor==null)return;
        DiagnosticRepository.Snapshot snapshot=DiagnosticRepository.latest();
        widgetTargets.clear();
        for(WidgetCalibrationBindings.Target target:snapshot.widgets){
            if(target.isActive())widgetTargets.add(target);
        }
        widgetCapturedAt=snapshot.observedAtMillis;
        widgetDensity=Float.isFinite(snapshot.density)&&snapshot.density>0
                ?snapshot.density:getResources().getDisplayMetrics().density;
        selectedWidget=null;widgetValues=null;widgetLeft=null;widgetRight=null;widgetTop=null;
        widgetPreview=null;widgetEnabledToggle=null;widgetValidity=null;
        widgetSaveProfileButton=null;widgetResetButton=null;widgetTargetTitle=null;
        widgetEditor.removeAllViews();
        widgetSelectButton.setText("Выбрать виджет");
        refreshWidgetValidity();
    }

    private void chooseWidget(){
        List<WidgetCalibrationBindings.Target> active=new ArrayList<>();
        for(WidgetCalibrationBindings.Target target:widgetTargets)if(target.isActive())active.add(target);
        if(active.isEmpty()){
            notice("Откройте рабочий стол, вернитесь и обновите список виджетов.");return;
        }
        String[] labels=new String[active.size()];
        for(int i=0;i<active.size();i++)labels[i]=widgetLabel(active.get(i));
        new AlertDialog.Builder(this).setTitle("Выберите номер оранжевой рамки")
                .setItems(labels,(dialog,index)->rebuildWidgetEditor(active.get(index)))
                .setNegativeButton("Отмена",null).show();
    }

    private String widgetLabel(WidgetCalibrationBindings.Target target){
        return "Виджет №"+target.index+" · "+target.bounds.width()+" × "+target.bounds.height()+" px";
    }

    private void rebuildWidgetEditor(WidgetCalibrationBindings.Target target){
        selectedWidget=target;widgetEditor.removeAllViews();
        widgetLeft=null;widgetRight=null;widgetTop=null;widgetPreview=null;widgetEnabledToggle=null;
        widgetSaveProfileButton=null;widgetResetButton=null;
        widgetTargetTitle=text(widgetEditor,widgetLabel(target),17,true);
        widgetSelectButton.setText("Выбран виджет №"+target.index+" · сменить");
        widgetValidity=text(widgetEditor,"",14,false);
        if(!target.isActive()){refreshWidgetValidity();return;}
        widgetValues=P0Preferences.readWidget(this,target);
        text(widgetEditor,target.persistent?"Поправки сохраняются для этого объекта."
                :"Временная привязка. После смены страницы выберите виджет заново. Поправки можно сохранить профилем и применить вручную.",14,false);
        widgetPreview=new CalibrationUi.SupportPreview(this);
        widgetEditor.addView(widgetPreview,new LinearLayout.LayoutParams(-1,dp(164)));
        widgetEnabledToggle=new Switch(this);
        widgetEnabledToggle.setText("Показывать линию опоры этого виджета");
        widgetEnabledToggle.setTextSize(15);widgetEnabledToggle.setChecked(widgetValues.enabled);
        widgetEditor.addView(widgetEnabledToggle);
        text(widgetEditor,"При выключении линии оранжевая рамка и её номер остаются видимыми для диагностики.",13,false);
        int widthDp=Math.min(2048,Math.max(1,(int)Math.ceil(target.bounds.width()/widgetDensity)));
        int heightDp=Math.min(2048,Math.max(1,(int)Math.ceil(target.bounds.height()/widgetDensity)));
        int horizontalMaximum=Math.max(widthDp,Math.max(widgetValues.leftInsetDp,widgetValues.rightInsetDp));
        widgetLeft=widgetControl(target,"Отступ слева",horizontalMaximum,widgetValues.leftInsetDp,0);
        widgetRight=widgetControl(target,"Отступ справа",horizontalMaximum,widgetValues.rightInsetDp,1);
        widgetTop=widgetControl(target,"Сдвиг от верха контейнера",Math.max(heightDp,widgetValues.topOffsetDp),widgetValues.topOffsetDp,2);
        widgetEnabledToggle.setOnCheckedChangeListener((button,checked)->{
            if(widgetBinding)return;
            Calibration.Widget next=widgetValuesFromControls();
            if(saveWidgetValues(target,next))return;
            widgetBinding=true;button.setChecked(widgetValues.enabled);widgetBinding=false;
        });
        widgetResetButton=button(widgetEditor,"Сбросить поправки этого виджета",()->{
            if(P0Preferences.resetWidgetCalibration(this,target))rebuildWidgetEditor(target);
            else staleWidget();
        });
        widgetSaveProfileButton=button(widgetEditor,"Сохранить текущие поправки профилем",()->{
            P0Preferences.WidgetProfile profile=P0Preferences.saveWidgetProfile(this,target);
            if(profile!=null)notice("Сохранено: "+profile.label);
            else if(!target.isActive())staleWidget();
            else notice("Не удалось сохранить профиль. Удалите ненужный профиль и повторите.");
        });
        refreshWidgetPreview();refreshWidgetValidity();
    }

    private CalibrationUi.DpControl widgetControl(WidgetCalibrationBindings.Target target,
            String label,int maximum,int value,int field){
        CalibrationUi.DpControl control=new CalibrationUi.DpControl(this,label,0,maximum,value,next->{
            Calibration.Widget current=widgetValuesFromControls();
            return saveWidgetValues(target,new Calibration.Widget(current.enabled,
                    field==0?next:current.leftInsetDp,field==1?next:current.rightInsetDp,
                    field==2?next:current.topOffsetDp));
        },this::refreshWidgetPreview);
        widgetEditor.addView(control);return control;
    }

    private Calibration.Widget widgetValuesFromControls(){
        return new Calibration.Widget(widgetEnabledToggle==null?widgetValues.enabled:widgetEnabledToggle.isChecked(),
                widgetLeft==null?widgetValues.leftInsetDp:widgetLeft.value(),
                widgetRight==null?widgetValues.rightInsetDp:widgetRight.value(),
                widgetTop==null?widgetValues.topOffsetDp:widgetTop.value());
    }

    private boolean saveWidgetValues(WidgetCalibrationBindings.Target target,Calibration.Widget values){
        if(!P0Preferences.setWidgetCalibration(this,target,values)){staleWidget();return false;}
        widgetValues=values;refreshWidgetPreview();refresh();return true;
    }

    private void refreshWidgetPreview(){
        if(widgetPreview==null||selectedWidget==null||widgetValues==null)return;
        Calibration.Widget values=widgetValuesFromControls();
        Geometry.Support support=Geometry.widgetSupport(selectedWidget.bounds,selectedWidget.bounds,
                values,widgetDensity,selectedWidget.index);
        widgetPreview.update(selectedWidget.bounds,support==null?0:support.left,support==null?0:support.right,
                support==null?0:support.y,support!=null&&support.lineVisible);
        if(widgetValidity!=null&&selectedWidget.isActive())widgetValidity.setText(
                !values.enabled?"Линия выключена. Контейнер остаётся видимым."
                :support==null?"Отступы не оставляют места для линии. Уменьшите их."
                :"На схеме показано положение линии внутри контейнера.");
    }

    private void refreshWidgetValidity(){
        if(widgetListStatus==null)return;
        int active=0;for(WidgetCalibrationBindings.Target target:widgetTargets)if(target.isActive())active++;
        widgetSelectButton.setEnabled(active>0);
        widgetListStatus.setText(active==0?"Нет активных виджетов в списке. Откройте нужную страницу рабочего стола, вернитесь и обновите список."
                :"Доступно виджетов: "+active+(DiagnosticRepository.latest().observedAtMillis!=widgetCapturedAt
                ?". Есть новое наблюдение; список можно обновить кнопкой.":"."));
        if(selectedWidget==null)return;
        boolean valid=selectedWidget.isActive();
        if(widgetLeft!=null)widgetLeft.setEnabled(valid);
        if(widgetRight!=null)widgetRight.setEnabled(valid);
        if(widgetTop!=null)widgetTop.setEnabled(valid);
        if(widgetEnabledToggle!=null)widgetEnabledToggle.setEnabled(valid);
        if(widgetResetButton!=null)widgetResetButton.setEnabled(valid);
        if(widgetSaveProfileButton!=null)widgetSaveProfileButton.setEnabled(valid);
        if(widgetValidity!=null&&!valid)widgetValidity.setText(
                "Страница или объект изменились. Обновите список и выберите виджет заново. Сохранённый профиль можно применить вручную.");
    }

    private void showWidgetProfiles(){
        List<P0Preferences.WidgetProfile> profiles=P0Preferences.savedWidgetProfiles(this);
        if(profiles.isEmpty()){notice("Профилей пока нет. Выберите виджет и сохраните его поправки.");return;}
        String[] names=new String[profiles.size()];
        for(int i=0;i<profiles.size();i++)names[i]=profiles.get(i).label;
        new AlertDialog.Builder(this).setTitle("Профили поправок виджетов")
                .setItems(names,(dialog,index)->showWidgetProfile(profiles.get(index)))
                .setNegativeButton("Закрыть",null).show();
    }

    private void showWidgetProfile(P0Preferences.WidgetProfile profile){
        WidgetCalibrationBindings.Target target=selectedWidget;
        Calibration.Widget values=profile.values;
        AlertDialog.Builder builder=new AlertDialog.Builder(this).setTitle(profile.label)
                .setMessage("Линия: "+(values.enabled?"включена":"выключена")
                        +"\nСлева: "+values.leftInsetDp+" dp\nСправа: "+values.rightInsetDp
                        +" dp\nСверху: "+values.topOffsetDp+" dp\n\n"
                        +(target!=null&&target.isActive()?"Применить к виджету №"+target.index+"?"
                        :"Чтобы применить профиль, сначала выберите активный виджет."))
                .setNegativeButton("Закрыть",null)
                .setNeutralButton("Удалить профиль",(dialog,which)->{
                    P0Preferences.deleteWidgetProfile(this,profile.id);notice("Профиль удалён");
                });
        if(target!=null&&target.isActive())builder.setPositiveButton("Применить",(dialog,which)->{
            if(P0Preferences.applyWidgetProfile(this,target,profile.id))rebuildWidgetEditor(target);
            else staleWidget();
        });
        builder.show();
    }

    private void staleWidget(){
        refreshWidgetValidity();notice("Привязка виджета изменилась. Обновите список и выберите его заново.");
    }

    private void notice(String message){
        android.widget.Toast.makeText(this,message,android.widget.Toast.LENGTH_LONG).show();
    }
}
