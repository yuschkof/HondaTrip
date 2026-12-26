using System;
using System.Linq;
using System.IO;
using System.Text;
using System.Diagnostics;
using System.Globalization;
using System.Collections.Generic;
using System.Threading;
using System.Windows.Forms;
partial class Direct {
 internal static readonly string folder=Path.Combine(AppDomain.CurrentDomain.BaseDirectory,"Trips");
 internal static object gate=new object();
 static readonly Stopwatch clock=Stopwatch.StartNew();
 static readonly CultureInfo inv=CultureInfo.InvariantCulture;
 internal static long Now {get{return clock.ElapsedMilliseconds;}}
 internal static volatile bool quit;
 internal static bool ended=true;
 internal static string error="",file="",warning="";
 internal static int count,issues;
 internal static long begin,tcm=-100000,ecm=-100000;
 internal static bool fast,normalDelay;
 // Accepted replies only. Never count a repaint or a value carried from an older packet.
 internal sealed class ReplyRate {
  readonly Queue<long> times=new Queue<long>();
  internal void Clear(){times.Clear();}
  internal void Add(long t){
   times.Enqueue(t);
   while(times.Peek()<t-10000)times.Dequeue();
  }
  internal string Display(long t){
   if(times.Count<3||t-times.Last()>3000||times.Last()==times.Peek())return "…";
   return (1000.0*(times.Count-1)/(times.Last()-times.Peek())).ToString("0.0",inv).Replace('.',',')+" Гц";
  }
 }
 internal static readonly ReplyRate clutchHz=new ReplyRate(),gearHz=new ReplyRate(),engineHz=new ReplyRate();
 internal static readonly Dictionary<string,string> values=new Dictionary<string,string>();
 internal static readonly Dictionary<string,long> received=new Dictionary<string,long>();
 static StreamWriter log;
 static readonly HashSet<string> seen=new HashSet<string>();
 internal static int groups{get{return seen.Count;}}
 internal static bool writing {get{return log!=null;}}
 internal static bool ready {get{return !quit&&!ended&&error==""&&groups==22&&Now-tcm<2500&&Now-ecm<5500;}}
 static readonly string[] fields=("gear_estimate status_hex touch1_mm touch2_mm touch3_mm command_mm position_mm delta_mm engine_rpm slip_rpm torque_Nm idle_target_rpm TCM_V clutch_C actuator_C board_C intake_C coolant_C ECM_rpm speed_kmh MAP_kPa throttle_pct load_pct ECT_C STFT_pct LTFT_pct timing_deg IAT_C MAF_gps").Split(' ');
 static Dictionary<string,string> Decode(string q,string r){
  var d=new Dictionary<string,string>();
  var b=Enumerable.Range(0,r.Length/2).Select(i=>Convert.ToByte(r.Substring(i*2,2),16)).ToArray();
  Func<int,int> u=i=>256*b[i]+b[i+1];
  Action<int,double> add=(i,x)=>d[fields[i]]=x.ToString("0.####",inv);
  if(q==allowed[5]){
   if(b.Length!=14||b[1]!=12||b[4]!=13||b[6]!=11||b[8]!=17||b[10]!=4||b[12]!=5)throw new InvalidDataException("OBD A");
   add(18,u(2)/4.0);add(19,b[5]);add(20,b[7]);add(21,b[9]/2.55);add(22,b[11]/2.55);add(23,b[13]-40);
  }else if(q==allowed[6]){
   if(b.Length!=12||b[1]!=6||b[3]!=7||b[5]!=14||b[7]!=15||b[9]!=16)throw new InvalidDataException("OBD B");
   add(24,(b[2]-128)*100.0/128);add(25,(b[4]-128)*100.0/128);add(26,b[6]/2.0-64);add(27,b[8]-40);add(28,u(10)/100.0);
  }else{
   int off=1;
   for(int i=4;i<q.Length;i+=4){
    string did=q.Substring(i,4);
    int len=did.StartsWith("24")||did=="266F"?38:56;
    if(off+len>b.Length||u(off)!=Convert.ToInt32(did,16))throw new InvalidDataException("DID "+did);
    Signal.Extract(d,did,b,off+2,len-2);
    int pos=off+6;
    Func<int,int> w=k=>unchecked((short)u(pos+2*k));
    if(did=="2490"){
     string h=u(pos+1).ToString("X4");
     d[fields[1]]="0x"+h;
     int req=b[pos+1],act=b[pos+2];
     d["request_code"]=req.ToString();d["actual_code"]=act.ToString();
     d[fields[0]]=req!=act?"transition":act==24?"N":act==16?"R":act>=1&&act<=6?act.ToString():"?";
    }
    if(did=="24D0"){for(int j=0;j<5;j++)add(j+2,w(j)/100.0);add(7,(w(4)-w(3))/100.0);}
    if(did=="2480"){add(8,w(11));add(9,w(4));add(10,w(1)/100.0);add(11,w(3));add(12,w(9)/100.0);add(13,w(10));for(int j=12;j<=15;j++)add(j+2,w(j));}
    off+=len;
   }
   if(off!=b.Length)throw new InvalidDataException("DID length");
  }
  return d;
 }
 internal static void Start(){
  lock(gate){
   if(!ready||writing)return;
   Directory.CreateDirectory(folder);
   string target=Path.Combine(folder,"Honda-"+DateTime.Now.ToString("yyyyMMdd-HHmmss-fff")+".csv");
   var stream=new StreamWriter(new FileStream(target,FileMode.CreateNew,FileAccess.Write,FileShare.Read),new UTF8Encoding(false));
   try{
    stream.AutoFlush=true;
    stream.WriteLine("utc_request,utc_received,elapsed_ms,duration_ms,him_timestamp_raw,ecu,request_hex,response_hex,status,"+string.Join(",",Columns));
   }catch{stream.Dispose();throw;}
   file=target;count=0;begin=Now;log=stream;
   SetThreadExecutionState(0x80000001);
  }
 }
 [System.Runtime.InteropServices.DllImport("kernel32.dll")]static extern uint SetThreadExecutionState(uint flags);
 internal static void Stop(){
  lock(gate){
   if(!writing)return;
   var old=log;log=null;
   SetThreadExecutionState(0x80000000);
   try{old.Dispose();}catch(Exception ex){error=ex.Message;}
  }
 }
 internal static void Fail(string text){lock(gate){error=text;Console.Error.WriteLine(text);}}
 // Fixed read-only schedule. A full HDS round plus extra clutch and OBD samples.
 static readonly int[] sequence={7,5,1,9,2,8,1,6,2,5,1,10,2,1,5,2,11,1,6,2,5,1,2,1};
 // One clutch response per slot. Stagger the slower reads, keeping every HDS group.
 static readonly int[] fastSequence=FastSequence();
 static int[] FastSequence(){
  var plan=new List<int>();
  for(int slot=0;slot<30;slot++){
   plan.Add(slot==0?7:slot%3==1?1:2);
   if(slot%2==0)plan.Add(5);
   switch(slot){
    case 1:plan.Add(8);break;
    case 7:plan.Add(9);break;
    case 15:plan.Add(10);break;
    case 23:plan.Add(11);break;
    case 5:case 13:case 21:case 29:plan.Add(6);break;
   }
  }
  return plan.ToArray();
 }
 static void Poll(bool check,Process port=null){
  int bad=0,step=0;
  var plan=sequence;
  long start=Now;
  while(!quit){
   if(fast&&plan==sequence&&ready){plan=fastSequence;step=0;}
   var q=allowed[plan[step]];
   step=(step+1)%plan.Length;
   bool early=plan==fastSequence&&!normalDelay&&(q==allowed[1]||q==allowed[2]);
   string utc=DateTime.UtcNow.ToString("O"),r="",status="OK";
   long sent=Now;
   try{r=port==null?Read(q,early):RemoteRead(port,q,early);}catch(IOException ex){status=ex.Message;}
   long recv=Now;
   string end=DateTime.UtcNow.ToString("O");
   var d=new Dictionary<string,string>();
   if(status=="OK")try{d=Decode(q,r);}catch(InvalidDataException ex){status=ex.Message;}
   lock(gate){
    // If the legacy driver cannot return a short frame promptly, keep the
    // priorities but restore the proven wait for the rest of this connection.
    if(early&&(status!="OK"||recv-sent>500))normalDelay=true;
    if(status=="OK"){
     bad=0;warning="";
     if(q.Substring(2,2)=="22")for(int j=4;j<q.Length;j+=4)seen.Add(q.Substring(j,4));
     foreach(var item in d){values[item.Key]=item.Value;received[item.Key]=recv;}
     if(d.ContainsKey("command_mm")){tcm=recv;clutchHz.Add(recv);}
     if(d.ContainsKey("actual_code"))gearHz.Add(recv);
     if(d.ContainsKey("ECM_rpm")){ecm=recv;engineHz.Add(recv);}
    }else{issues++;bad++;warning=status;}
    if(writing&&sent>=begin){
     string row=string.Join(",",utc,end,sent-begin,recv-sent,r==""?"":deviceTime.ToString(),q.StartsWith("1E")?"iSHIFT":"PGM-FI",q.Substring(2),r,status.Replace(',',' ').Replace('\r',' ').Replace('\n',' '));
     log.WriteLine(row+","+string.Join(",",Columns.Select(k=>d.ContainsKey(k)?d[k]:"")));
     if(status=="OK")count++;
    }
    if(check&&!writing&&ready){Start();Console.WriteLine(file);}
    if(check&&((writing&&Now-begin>24000)||Now-start>43000))break;
   }
   if(bad>=4)throw new IOException("Потеря связи. "+status);
   if(bad>0)Thread.Sleep(350);
  }
  if(check){
   Console.WriteLine("groups="+groups+" saved="+count+" issues="+issues);
   if(count<25||groups!=22)throw new IOException("Check failed");
  }
 }
 internal static void Reset(bool fastMode=false){
  lock(gate){
   fast=fastMode;normalDelay=false;
   clutchHz.Clear();gearHz.Clear();engineHz.Clear();
   quit=false;ended=false;error=warning=file="";issues=count=0;
   seen.Clear();values.Clear();received.Clear();tcm=ecm=-100000;
  }
 }
 static readonly string[] Columns=fields.Concat(new[]{"request_code","actual_code"}).Concat(Signal.all.Select(f=>f.key)).ToArray();
 internal static void Worker(){try{Run("live");}finally{lock(gate){ended=true;}}}
 [STAThread]static int Main(string[] args){
  Thread.CurrentThread.CurrentCulture=inv;
  if(args.Length==1&&args[0]=="--him-worker")return PortWorker();
  bool owner;
  using(var only=new Mutex(true,@"Local\HondaFK2ReadOnly",out owner)){
   if(!owner){if(args.Length==0)MessageBox.Show("Программа уже открыта.");return 2;}
   try{
    if(args.Length==1&&new[]{"test","check","bench"}.Contains(args[0]))return Run(args[0]);
    if(args.Length!=0)return 2;
    Application.EnableVisualStyles();
    Application.SetCompatibleTextRenderingDefault(false);
#if GUI
    Application.Run(new Dashboard());
#endif
    return 0;
   }finally{quit=true;Stop();}
  }
 }
}
