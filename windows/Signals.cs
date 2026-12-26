using System;
using System.IO;
using System.Collections.Generic;
using System.Reflection;
using System.Linq;
using System.Web.Script.Serialization;
using System.Globalization;
class Signal {
 public string key{get;set;} public string label{get;set;} public string unit{get;set;} public string did{get;set;}
 public int offset{get;set;} public int width{get;set;} public int mask{get;set;} public bool bit{get;set;}
 public double factor{get;set;} public double add{get;set;} public bool signed{get;set;}
 public object[][] states{get;set;}
 public string info{get;set;}
 internal string Read(byte[] data,int start,int len){
  int n=0;
  for(int j=0;j<width;j++){
   int i=offset+j-(len==36?4:6);
   if(i<0||offset+j>=len||(data[start+(i>>3)]&(128>>(i%8)))==0)return "";
   n=n*256+(data[start+offset+j]&mask);
  }
  if(bit)n=n==0?0:1;
  if(signed)n=unchecked((short)n);
  if(key=="FI_MFCYL")return Convert.ToString(n,2).PadLeft(8,'0');
  if(states.Length!=0){
   foreach(var e in states)if(n>=Convert.ToDouble(e[0])&&n<=Convert.ToDouble(e[1]))return (string)e[2];
   return "raw_"+n;
  }
  return (n*factor+add).ToString("0.######",CultureInfo.InvariantCulture);
 }
 public static readonly Signal[] all=Load();
 static Signal[] Load(){
  using(var s=new StreamReader(Assembly.GetExecutingAssembly().GetManifestResourceStream("signals.json")))
   return new JavaScriptSerializer().Deserialize<Signal[]>(s.ReadToEnd());
 }
 static readonly ILookup<string,Signal> byDid=all.ToLookup(v=>v.did);
 internal static void Extract(Dictionary<string,string> dst,string id,byte[] b,int start,int len){
  foreach(var f in byDid[id])dst[f.key]=f.Read(b,start,len);
 }
}
