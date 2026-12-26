// Offline regression test. Only a child of this test executable supplies replies.
using System;
using System.IO;
using System.Linq;
using System.Diagnostics;
using System.Collections.Generic;
partial class Direct {
 static void Require(bool ok,string message){if(!ok)throw new Exception(message);}
 static readonly Dictionary<int,List<int>> latency=new Dictionary<int,List<int>>();
 static readonly Dictionary<int,string> samples=new Dictionary<int,string>();
 static void LoadSamples(){
  foreach(string f in Directory.GetFiles(Path.Combine(AppDomain.CurrentDomain.BaseDirectory,"..","samples","trips"),"Honda-20261226-*.csv")){
   foreach(string line in File.ReadLines(f).Skip(1)){
    var r=line.Split(',');
    if(r[8]!="OK")continue;
    int index=Array.FindIndex(allowed,q=>q.Substring(2)==r[6]);
    if(!sequence.Contains(index))continue;
    Decode(allowed[index],r[7]);
    if(!latency.ContainsKey(index))latency.Add(index,new List<int>());
    latency[index].Add(int.Parse(r[3]));
    samples[index]=r[7];
   }
  }
  foreach(var v in latency.Values)v.Sort();
 }
 static void Simulate(int[] plan,bool shorter){
  long duration=0;
  foreach(int i in plan){
   var ms=latency[i];
   duration+=ms[ms.Count/2]-(shorter?DelayMs(allowed[i],false)-DelayMs(allowed[i],true):0);
  }
  Console.WriteLine("Median timing model: {0} ms per round, clutch {1:F2}, gear {2:F2}, engine {3:F2} Hz",
   duration,plan.Count(i=>i==1||i==2||i==7)*1000.0/duration,
   plan.Count(i=>i==2||i==7)*1000.0/duration,plan.Count(i=>i==5)*1000.0/duration);
 }
 static int Mock(string mode){
  int n=0,quick=0;
  bool fallback=false;
  string line;
  while((line=Console.ReadLine())!=null){
   bool early=line.StartsWith("fast ");
   int i=int.Parse(early?line.Substring(5):line);
   if(early&&(mode=="standard"||fallback||!(i==1||i==2)))return 3;
   if(early)quick++;
   if(++n>140){
    Console.WriteLine("stop done");
    return mode=="standard"||quick>0?0:4;
   }
   if(early&&mode=="failure"){fallback=true;Console.WriteLine("err replay");continue;}
   if(early&&mode=="slow"){fallback=true;System.Threading.Thread.Sleep(550);}
   Console.WriteLine(n+" "+samples[i]);
  }
  return 5;
 }
 internal static int Replay(string[] args){
  LoadSamples();
  if(args.Length>0)return Mock(args[0]);
  Require(sequence.Distinct().OrderBy(i=>i).SequenceEqual(fastSequence.Distinct().OrderBy(i=>i)),"Request set changed");
  Require(DelayMs(allowed[1],true)==71&&DelayMs(allowed[2],true)==99,"Short delay");
  Require(DelayMs(allowed[1],false)==142&&DelayMs(allowed[2],false)==198,"Original delay");
  foreach(int i in sequence.Where(i=>i!=1&&i!=2))Require(DelayMs(allowed[i],true)==DelayMs(allowed[i],false),"Other delays");
  Simulate(sequence,false);Simulate(fastSequence,false);Simulate(fastSequence,true);
  var hz=new ReplyRate();
  for(int i=0;i<=30;i++)hz.Add(i*400);
  Require(hz.Display(12000)=="2,5 Гц"&&hz.Display(16000)=="…","Rate display");
  foreach(string mode in new[]{"standard","fast","failure","slow"}){
   Reset(mode!="standard");
   Require(groups==0&&!ready&&!normalDelay&&clutchHz.Display(Now)=="…","Reset");
   var opt=new ProcessStartInfo(ApplicationPath(),mode){CreateNoWindow=true,UseShellExecute=false,RedirectStandardInput=true,RedirectStandardOutput=true};
   using(var p=Process.Start(opt)){
    p.StandardInput.AutoFlush=true;
    try{Poll(false,p);throw new Exception("Missing mock shutdown");}
    catch(InvalidOperationException e){Require(e.Message=="done",e.Message);}
    p.WaitForExit();
    Require(p.ExitCode==0&&groups==22&&ready&&!writing,"Replay "+mode);
    Require(normalDelay==(mode=="failure"||mode=="slow")&&issues==(mode=="failure"?1:0),"Fallback "+mode);
    Require(Columns.All(k=>values.ContainsKey(k)),"Incomplete data");
    Console.WriteLine("{0}: {1} groups, {2} columns, fallback={3}, issues={4}",mode,groups,Columns.Length,normalDelay,issues);
   }
  }
  return 0;
 }
}
class ReplayTest {
 public static int Main(string[] args){
  try{return Direct.Replay(args);}catch(Exception ex){Console.Error.WriteLine(ex);return 1;}
 }
}
