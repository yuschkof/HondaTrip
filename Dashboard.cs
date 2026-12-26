using System;
using System.IO;
using System.Drawing;
using System.Windows.Forms;
using System.Threading;
using System.Diagnostics;
using D=Direct;
class Dashboard : Form {
 readonly Color ink=Color.FromArgb(19,36,57),soft=Color.FromArgb(83,104,126),good=Color.FromArgb(0,110,86),red=Color.FromArgb(188,42,52),blue=Color.FromArgb(20,80,178);
 Label state,info,stats,path,tc,ec;
 Label[] nums=new Label[12];
 Button record,open,port;
 readonly CheckBox fast=new CheckBox();
 Thread worker;
 System.Windows.Forms.Timer timer=new System.Windows.Forms.Timer();
 bool closing;
 Label L(Control p,string s,int x,int y,int w,int h,float size,Color color,bool bold=false,bool right=false){
  var z=new Label{Text=s,Left=x,Top=y,Width=w,Height=h,Font=new Font("Segoe UI",size,bold?FontStyle.Bold:FontStyle.Regular,GraphicsUnit.Pixel),ForeColor=color,TextAlign=right?ContentAlignment.MiddleRight:ContentAlignment.MiddleLeft,AutoEllipsis=true};
  p.Controls.Add(z);return z;
 }
 Button Btn(string s,int x,int y,int w,int h,Color bg,Color fg,int size){
  var b=new Button{Text=s,Left=x,Top=y,Width=w,Height=h,BackColor=bg,ForeColor=fg,Cursor=Cursors.Hand,FlatStyle=FlatStyle.Flat,Font=new Font("Segoe UI",size,FontStyle.Bold,GraphicsUnit.Pixel)};
  b.FlatAppearance.BorderSize=0;Controls.Add(b);return b;
 }
 Panel Card(int x){
  var p=new Panel{Left=x,Top=104,Width=394,Height=305,BackColor=Color.White};Controls.Add(p);return p;
 }
 static readonly string[] keys={"command_mm","position_mm","delta_mm","touch1_mm","slip_rpm","clutch_C","ECM_rpm","speed_kmh","MAP_kPa","throttle_pct","load_pct","ECT_C"};
 static readonly string[] units={" мм"," мм"," мм"," мм"," об/мин"," °C"," об/мин"," км/ч"," кПа"," %"," %"," °C"};
 public Dashboard(){
  Text="Honda • Запись поездки";AutoScaleMode=AutoScaleMode.None;FormBorderStyle=FormBorderStyle.FixedSingle;MaximizeBox=false;
  StartPosition=FormStartPosition.CenterScreen;ClientSize=new Size(840,568);BackColor=Color.FromArgb(235,240,246);
  var bar=new Panel{Left=0,Top=0,Width=840,Height=87,BackColor=ink};Controls.Add(bar);
  L(bar,"Honda Civic   /   FK2",20,9,300,38,24,Color.White,true);
  L(bar,"HIM   •   COM1   /   Только чтение",21,45,331,28,14,Color.LightSteelBlue);
  state=L(bar,"COM1 не подключён",330,9,489,38,21,Color.White,true,true);
  info=L(bar,"",310,45,509,28,14,Color.LightSteelBlue,false,true);
  var a=Card(18);var b=Card(428);
  L(a,"i-SHIFT",16,7,190,41,21,ink,true);L(b,"Двигатель",16,7,190,41,21,ink,true);
  tc=L(a,"",111,9,267,38,14,good,true,true);ec=L(b,"",190,9,187,38,14,good,true,true);
  string[] names={"Команда сцепления","Положение сцепления","Факт минус команда","Точка касания 1","Проскальзывание","Температура сцепления","Обороты двигателя","Скорость","Давление во впуске","Дроссель","Нагрузка","Температура ОЖ"};
  for(int i=0;i<12;i++){
   var p=i<6?a:b;int y=52+i%6*41;
   var divider=new Panel{Left=16,Top=y,Width=362,Height=1,BackColor=BackColor};p.Controls.Add(divider);
   L(p,names[i],16,y+1,212,39,15,soft);
   nums[i]=L(p,"—",218,y+1,159,39,18,ink,true,true);
  }
  fast.SetBounds(18,420,166,39);fast.Text="Быстрый опрос";fast.ForeColor=blue;
  fast.Font=new Font("Segoe UI",16,FontStyle.Bold,GraphicsUnit.Pixel);Controls.Add(fast);
  stats=L(this,"",186,420,352,39,16,ink,true);
  path=L(this,"",18,459,527,34,14,soft);
  open=Btn("Папка поездок",18,506,164,41,Color.White,blue,15);
  open.Click+=delegate{try{Directory.CreateDirectory(D.folder);Process.Start(new ProcessStartInfo(D.folder){UseShellExecute=true});}catch(Exception ex){MessageBox.Show(ex.Message);}};
  var detail=Btn("Все параметры",193,506,158,41,Color.White,blue,15);
  detail.Click+=delegate{if(details==null||details.IsDisposed){details=new SignalView();details.Show(this);}else details.Activate();};
  port=Btn("Занять COM1",362,506,172,41,blue,Color.White,15);
  port.Click+=delegate{
   if(closing||D.writing||!port.Enabled)return;
   port.Enabled=false;
   if(worker!=null&&worker.IsAlive)D.quit=true;
   else Connect();
   UpdateData();
  };
  record=Btn("Записать",550,433,272,102,blue,Color.White,23);
  record.Enabled=false;
  record.Click+=delegate{
   try{
    if(D.writing)D.Stop();
    else D.Start();
   }catch(Exception ex){MessageBox.Show("Не удалось начать запись. "+ex.Message);}
   UpdateData();
  };
  Shown+=delegate{UpdateData();timer.Start();};
  timer.Interval=200;timer.Tick+=delegate{UpdateData();};
  FormClosing+=delegate(object sender,FormClosingEventArgs e){
   if(!closing&&D.writing&&e.CloseReason==CloseReason.UserClosing&&MessageBox.Show("Остановить запись, сохранить файл и закрыть программу?","Запись поездки",MessageBoxButtons.YesNo,MessageBoxIcon.Question,MessageBoxDefaultButton.Button2)!=DialogResult.Yes){e.Cancel=true;return;}
   closing=true;port.Enabled=false;D.quit=true;D.Stop();
   if(worker!=null&&worker.IsAlive){e.Cancel=true;record.Enabled=false;state.Text="Отключение…";}
  };
 }
 SignalView details;
 void Connect(){
  D.Reset(fast.Checked);worker=new Thread(D.Worker);worker.IsBackground=true;worker.SetApartmentState(ApartmentState.STA);worker.Start();
 }
 void UpdateData(){
  if(closing){if(!worker.IsAlive){timer.Stop();Close();}return;}
  lock(D.gate){
   if(D.ended&&D.writing)D.Stop();
   bool rec=D.writing,ok=D.ready,active=worker!=null&&worker.IsAlive;
   bool releasing=active&&(D.quit||D.ended);
   fast.Enabled=!active&&!rec;
   port.Enabled=!rec&&!releasing;
   port.Text=!active?"Занять COM1":releasing?"Освобождаю…":"Освободить COM1";
   port.BackColor=!port.Enabled?Color.LightSteelBlue:active?Color.White:blue;
   port.ForeColor=active?blue:Color.White;
   if(!active||releasing){
    bool failed=D.error!="";
    state.Text=releasing?"Освобождаю COM1…":failed?"COM1 отключён":worker==null?"COM1 не подключён":"COM1 освобождён";
    state.ForeColor=releasing?Color.Khaki:failed?Color.LightSalmon:Color.White;
    info.Text=releasing?"Завершаю обмен с HIM":failed?(D.error=="HDS"?"Обнаружена HDS. Для подключения закройте её.":D.error):"HondaTrip не использует порт";
    tc.Text=ec.Text="Нет связи";tc.ForeColor=ec.ForeColor=soft;
    foreach(var z in nums)z.Text="—";
    record.Text="Записать";record.Enabled=false;record.BackColor=Color.LightSteelBlue;
    stats.Text=releasing?"Дождитесь отключения":D.error=="HDS"?"Порт оставлен для HDS":failed?"Проверьте подключение HIM":worker==null?"Для чтения нажмите «Занять COM1»":"Можно открыть HDS";
    path.Text=D.file!=""?D.file:"Перед подключением HondaTrip закройте HDS";
    return;
   }
   state.Text=!ok?(rec?"Запись • задержка данных":"Проверка связи…"):rec?"●  Идёт запись":"●  Данные поступают";
   state.ForeColor=!ok?Color.Khaki:rec?Color.FromArgb(255,150,153):Color.Aquamarine;
   info.Text=D.warning!=""?D.warning:(D.fast?(D.normalDelay?"Приоритет • обычная пауза":ok?"Быстрый опрос":"Проверка")+"   /   ":"")+"Группы HDS   "+D.groups+" / 22     •     Ошибки   "+D.issues;
   bool freshT=!D.ended&&D.Now-D.tcm<2500,freshE=!D.ended&&D.Now-D.ecm<5500;
   long now=D.Now;
   tc.Text=freshT?"Сцепл. "+D.clutchHz.Display(now)+"  •  КПП "+D.gearHz.Display(now):"Нет данных";
   ec.Text=freshE?"OBD  "+D.engineHz.Display(now):"Нет данных";
   tc.ForeColor=freshT?good:red;ec.ForeColor=freshE?good:red;
   for(int i=0;i<12;i++){
    string v;
    nums[i].Text=(i<6?freshT:freshE)&&D.values.TryGetValue(keys[i],out v)?(i==9||i==10?double.Parse(v,System.Globalization.CultureInfo.InvariantCulture).ToString("0.0",System.Globalization.CultureInfo.InvariantCulture):v).Replace('.',',')+units[i]:"—";
   }
   string duration=TimeSpan.FromMilliseconds(D.Now-D.begin).ToString(@"hh\:mm\:ss");
   stats.Text=rec?duration+"    /    Ответов сохранено  "+D.count:D.ended?"Проверьте адаптер и зажигание":D.file!=""?"Файл закрыт   /   Ответов  "+D.count:ok?"Можно начать запись":"Ожидание данных двух блоков";
   path.Text=D.file!=""?D.file:"Файлы CSV сохраняются в "+D.folder;
   record.Text=rec?"Остановить":"Записать";
   record.Enabled=rec||ok;record.BackColor=rec?red:record.Enabled?blue:Color.LightSteelBlue;
  }
 }
}
