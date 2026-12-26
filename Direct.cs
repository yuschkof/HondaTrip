using System;
using System.IO;
using System.Linq;
using System.Diagnostics;
using System.Text;
using System.Threading;
using System.Runtime.InteropServices;
using System.Globalization;
partial class Direct {
 const string dir=@"C:\GenRad\DiagSystem\Runtime", dll=dir+@"\HS253432.dll";
 [DllImport("kernel32.dll",CharSet=CharSet.Unicode)]static extern bool SetDllDirectory(string path);
 [DllImport(dll)]static extern int PassThruConnect(int protocol,int flags,out int channel);
 [DllImport(dll)]static extern int PassThruDisconnect(int channel);
 [DllImport(dll)]static extern int PassThruGetLastError(StringBuilder err);
 [DllImport(dll)]static extern int PassThruStartMsgFilter(int ch,int type,byte[] mask,byte[] pattern,byte[] flow,out int filter);
 [DllImport(dll)]static extern int PassThruWriteMsgs(int ch,byte[] msg,ref int count,int timeout);
 [DllImport(dll)]static extern int PassThruReadMsgs(int ch,[In,Out]byte[] msg,ref int count,int timeout);
 static int ch;
 static void Check(int e,string op){
  if(e==0)return;
  var s=new StringBuilder(512);PassThruGetLastError(s);
  throw new IOException(op+" error "+e+" "+s);
 }
 static byte[] Msg(string hex){
  var m=new byte[24+4128];m[0]=6;m[8]=0x40;m[9]=1;
  m[16]=(byte)(hex.Length/2);
  for(int i=0;i<m[16];i++)m[24+i]=Convert.ToByte(hex.Substring(i*2,2),16);
  return m;
 }
 static void Filter(string id){
  int f;Check(PassThruStartMsgFilter(ch,3,Msg("FFFFFFFF"),Msg("18DAF1"+id),Msg("18DA"+id+"F1"),out f),"filter "+id);
  Console.WriteLine("Filter "+id+" "+f);
 }
 static readonly string[] allowed={"1E2224D0","1E22248024D0","1E222490248024D0","10222610","10010C","10010C0D0B110405","100106070E0F10",
 "1E222490248024D0248124D1","1E2224D524D224D3","102226102612266826112660","102226612664261326662662","1022266326652670266F"};
 static uint deviceTime;
 static int DelayMs(string q,bool early){
  if(!q.Substring(2).StartsWith("22"))return 0;
  int delay=(q.Length-4)/4*(q.StartsWith("1E")?56:81)+30;
  return early&&(q==allowed[1]||q==allowed[2])?delay/2:delay;
 }
 static string Read(string q,bool early=false){
  if(!allowed.Contains(q))throw new Exception("Unsupported request");
  string id=q.Substring(0,2),cmd=q.Substring(2);var m=Msg("18DA"+id+"F1"+cmd);m[20]=m[16];
  int n=1;
  Check(PassThruWriteMsgs(ch,m,ref n,0),"request "+q);if(n!=1)throw new IOException("Request not queued");
  int delay=DelayMs(q,early);
  if(delay>0)Thread.Sleep(delay);
  for(int i=0;i<4;i++){
   var b=new byte[3*4152];n=i==0?2:1;
   int e=PassThruReadMsgs(ch,b,ref n,900);
   if(n<1||n>2||(e!=0&&e!=16&&e!=9)){Check(e,"read "+q);throw new IOException("Timeout "+q);}
   if(n==2){if(BitConverter.ToInt32(b,4152)!=6)throw new IOException("Unexpected stride");Buffer.BlockCopy(b,4152,b,0,4152);}
   int len=BitConverter.ToInt32(b,16);
   if(len<4||len>4128)throw new IOException("Invalid length");
   if((b[4]&11)!=0||len==4)continue;
   string h=BitConverter.ToString(b,24,len).Replace("-","");
   if(!h.StartsWith("18DAF1"+id))continue;
   string r=h.Substring(8);
   if(r.StartsWith("7F"))throw new IOException(q+" negative "+r);
   if(r.StartsWith(cmd.StartsWith("22")?"62"+cmd.Substring(2,4):"41"+cmd.Substring(2,2))){
    deviceTime=BitConverter.ToUInt32(b,12);return r;
   }
  }
  throw new IOException("No matching response for "+q);
 }
 static void Test(){
  foreach(string q in allowed){
   var timer=Stopwatch.StartNew();
   try{string r=Read(q);Console.WriteLine(q+" "+timer.ElapsedMilliseconds+"ms "+r);}
   catch(IOException e){Console.WriteLine(e.Message);if(q==allowed[0])throw;}
   Thread.Sleep(100);
  }
 }
 static void Bench(){
  var timer=Stopwatch.StartNew();
  for(int i=0;i<40;i++){
   var q=allowed[i%4==3?new[]{5,6,7,8,9,10,11,5,6,7}[i/4]:i%4==1?2:1];
   long start=timer.ElapsedMilliseconds;
   string r=Read(q);
   Console.WriteLine(q+" "+(timer.ElapsedMilliseconds-start)+"ms "+r.Length);
  }
  Console.WriteLine("Total ms "+timer.ElapsedMilliseconds);
 }
 internal static bool HdsRunning(){
  foreach(string name in new[]{"testman","DataListClient","SysNav"}){
   var processes=Process.GetProcessesByName(name);
   foreach(var p in processes)p.Dispose();
   if(processes.Length!=0)return true;
  }
  return false;
 }
 // The GUI never loads the legacy HIM driver. Exiting this helper also releases
 // any open device handles retained by the DLL after PassThruDisconnect.
 static int PortWorker(){
  if(!Console.IsInputRedirected||!Console.IsOutputRedirected)return 2;
  using(var output=new StreamWriter(Console.OpenStandardOutput(),new UTF8Encoding(false)){AutoFlush=true}){
   Console.SetOut(TextWriter.Null);
   try{
    if(Console.ReadLine()!="open")return 2;
    if(HdsRunning())throw new IOException("HDS");
    if(!SetDllDirectory(dir))throw new IOException("DLL directory");
    Check(PassThruConnect(6,unchecked((int)0x80000100),out ch),"COM1");
    try{
     Filter("1E");Filter("10");output.WriteLine("ready");
     string line;
     while((line=Console.ReadLine())!=null){
      bool early=line.StartsWith("fast ");
      if(early)line=line.Substring(5);
      int index;
      if(!int.TryParse(line,out index)||!sequence.Contains(index))break;
      if(HdsRunning())throw new IOException("HDS");
      try{
       string data=Read(allowed[index],early);
       output.WriteLine(deviceTime+" "+data);
      }catch(IOException ex){output.WriteLine("err "+ex.Message.Replace('\n',' ').Replace('\r',' '));}
     }
    }finally{Check(PassThruDisconnect(ch),"Disconnect");}
    return 0;
   }catch(Exception ex){output.WriteLine("stop "+ex.Message.Replace('\n',' ').Replace('\r',' '));return 1;}
  }
 }
 static string GetReply(Process p){
  var line=p.StandardOutput.ReadLine();
  if(line==null)throw new InvalidOperationException("Связь с драйвером HIM прервана");
  if(line.StartsWith("stop "))throw new InvalidOperationException(line.Substring(5));
  return line;
 }
 static string RemoteRead(Process p,string q,bool early){
  p.StandardInput.WriteLine((early?"fast ":"")+Array.IndexOf(allowed,q));
  string line=GetReply(p);
  if(line.StartsWith("err "))throw new IOException(line.Substring(4));
  int pos=line.IndexOf(' ');
  deviceTime=uint.Parse(line.Substring(0,pos));
  return line.Substring(pos+1);
 }
 static void Live(){
  if(HdsRunning())throw new IOException("HDS");
  var start=new ProcessStartInfo(ApplicationPath(),"--him-worker"){
   CreateNoWindow=true,UseShellExecute=false,RedirectStandardInput=true,RedirectStandardOutput=true,
   StandardOutputEncoding=new UTF8Encoding(false),WorkingDirectory=AppDomain.CurrentDomain.BaseDirectory};
  using(var p=Process.Start(start)){
   try{
    p.StandardInput.AutoFlush=true;
    p.StandardInput.WriteLine("open");
    if(GetReply(p)!="ready")throw new IOException("Ошибка подключения HIM");
    Poll(false,p);
   }finally{
    try{p.StandardInput.Close();}catch(IOException){}
    p.WaitForExit();
    if(p.ExitCode!=0&&quit)Fail("Сеанс HIM завершён с ошибкой");
   }
  }
 }
 static string ApplicationPath(){return System.Reflection.Assembly.GetExecutingAssembly().Location;}
 static int Run(string mode){
  try{
   if(mode=="live"){Live();return 0;}
   if(HdsRunning())throw new IOException("Close HDS first");
   if(!SetDllDirectory(dir))throw new IOException("DLL directory");
   Console.WriteLine("Connecting HIM ...");
   Check(PassThruConnect(6,unchecked((int)0x80000100),out ch),"connect");
   try{Console.WriteLine("Connected "+ch);Filter("1E");Filter("10");if(mode=="test")Test();else if(mode=="bench")Bench();else Poll(mode=="check");}
   finally{Console.WriteLine("Disconnect "+PassThruDisconnect(ch));}
   return 0;
  }catch(Exception e){Fail(e.Message);return 1;}
 }
}
