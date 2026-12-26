// x64 Windows 10. Passive UCX consumer, no COM access. No ETL file.
// Only CH340 on PCI 00:14.0, root hub port 4, bulk endpoints 02 and 82.
using System;
using System.Diagnostics;
using System.IO;
using System.Collections.Generic;
using System.Runtime.InteropServices;
using System.Threading;
using System.Management;
using M=System.Runtime.InteropServices.Marshal;

class HondaCapture {
    static Guid provider=new Guid("36DA592D-E43A-4E28-AF6F-4BC57C5A11E8");
    const string name="HondaCH340COM1";
    [DllImport("advapi32.dll",CharSet=CharSet.Unicode)] static extern uint StartTraceW(out ulong h,string n,IntPtr p);
    [DllImport("advapi32.dll",CharSet=CharSet.Unicode)] static extern uint ControlTraceW(ulong h,string n,IntPtr p,uint code);
    [DllImport("advapi32.dll")] static extern uint EnableTraceEx2(ulong h,ref Guid g,uint on,byte level,ulong any,ulong all,uint timeout,IntPtr opt);
    [DllImport("advapi32.dll",CharSet=CharSet.Unicode,SetLastError=true)] static extern ulong OpenTraceW(IntPtr logfile);
    [DllImport("advapi32.dll")] static extern uint ProcessTrace(ulong[] h,uint count,IntPtr from,IntPtr to);
    [DllImport("advapi32.dll")] static extern uint CloseTrace(ulong h);
    delegate void EventFn(IntPtr rec);
    static EventFn callback=Receive;
    static IntPtr Blank(int n){var p=M.AllocHGlobal(n); M.Copy(new byte[n],0,p,n);return p;}
    static long ctrl,dev;
    static int[] totals=new int[100], counts=new int[100];

    static Dictionary<long,byte> pipes=new Dictionary<long,byte>();
    static volatile int callbacks,rx,tx,errors,skipped,devices;
    static volatile bool end;
    static StreamWriter log;
    static bool Connected(){
        using(var search=new ManagementObjectSearcher("SELECT PNPDeviceID FROM Win32_PnPEntity WHERE Name LIKE '%CH340 (COM1)' AND ConfigManagerErrorCode=0")){
            foreach(ManagementObject d in search.Get()){
                string id=(string)d["PNPDeviceID"];
                if(!id.StartsWith(@"USB\VID_1A86&PID_7523\",StringComparison.OrdinalIgnoreCase))continue;
                using(var k=Microsoft.Win32.Registry.LocalMachine.OpenSubKey(@"SYSTEM\CurrentControlSet\Enum\"+id)){
                    if(k!=null && (string)k.GetValue("LocationInformation")=="Port_#0004.Hub_#0001")return true;
                }
            }
        }
        return false;
    }
    static void Receive(IntPtr rec){
        try {
            callbacks++; if(end || (Guid)M.PtrToStructure(IntPtr.Add(rec,24),typeof(Guid))!=provider)return;
            int id=M.ReadInt16(rec,40), n=(ushort)M.ReadInt16(rec,86);
            IntPtr p=M.ReadIntPtr(rec,96);
            if(p==IntPtr.Zero || n<24)return;
            long c=M.ReadInt64(p);
            if(id<100)totals[id]++;
            if(id>=26 && id<=29 && dev!=0 && (M.ReadInt64(p,8)==dev || pipes.ContainsKey(M.ReadInt64(p,16)))){
                counts[id]++;
                if((counts[id]<=2 || (id==29 && counts[id]==3)) && n>=80) Status("Target event "+id+" size="+n+" v="+M.ReadByte(rec,42)+" devMatch="+(M.ReadInt64(p,8)==dev)+" epMatch="+pipes.ContainsKey(M.ReadInt64(p,16))+" buf="+M.ReadInt32(p,76)+" length="+(n>=174?(ushort)M.ReadInt16(p,172):0));
            }
            if(id==3 && n>=28) Status("PCI "+M.ReadInt32(p,12)+"."+M.ReadInt32(p,16)+"."+M.ReadInt32(p,20));
            if(id==3 && n>=28 && M.ReadInt32(p,12)==0 && M.ReadInt32(p,16)==20 && M.ReadInt32(p,20)==0)ctrl=c;
            if(id==5 && n>=56){
                devices++;
                if(c!=0 && c==ctrl && M.ReadInt32(p,28)==1 && M.ReadInt32(p,32)==4)dev=M.ReadInt64(p,16);
            }
            if(dev==0)return;
            if(id==15 && M.ReadInt64(p,16)==dev){end=true;return;}
            if(id==6 && c==dev && n>=31 && (M.ReadByte(p,27)&3)==2){
                byte ep=M.ReadByte(p,26);
                if(ep==2 || ep==130)pipes[M.ReadInt64(p,16)]=ep;
            }
            if((id!=29 && id!=28) || c!=ctrl || M.ReadInt64(p,8)!=dev || n<174)return;
            byte endpoint;
            if(!pipes.TryGetValue(M.ReadInt64(p,16),out endpoint)){skipped++;return;}
            int count=(ushort)M.ReadInt16(p,172);
            if(count==0)return;
            if(count+174!=n || M.ReadInt32(p,44)!=0 || M.ReadInt32(p,76)!=count){errors++;return;}
            var data=new byte[count]; M.Copy(IntPtr.Add(p,174),data,0,count);
            if(log==null){log=new StreamWriter(new FileStream(file+".csv",FileMode.CreateNew,FileAccess.Write,FileShare.Read)); log.AutoFlush=true; log.WriteLine("utc,direction,hex");}
            log.WriteLine("{0},{1},{2}",DateTime.FromFileTimeUtc(M.ReadInt64(rec,16)).ToString("O"),endpoint==130?"RX":"TX",BitConverter.ToString(data).Replace("-",""));
            if(endpoint==130)rx++;else tx++;
        }catch{errors++;end=true;}
    }
    static void Check(uint code,string fn){if(code!=0)throw new Exception(fn+": "+new System.ComponentModel.Win32Exception((int)code).Message);}
    static string root=AppDomain.CurrentDomain.BaseDirectory;
    static string file=Path.Combine(root,"HIM-"+DateTime.Now.ToString("yyyyMMdd-HHmmss"));
    static void Status(string msg){
        string line=DateTime.Now.ToString("T")+" "+msg+" received="+callbacks+" controller="+(ctrl!=0)+" devices="+devices+" target="+(dev!=0)+" endpoints="+pipes.Count+" RX="+rx+" TX="+tx+" skipped="+skipped+" errors="+errors;
        File.AppendAllText(file+".status",line+Environment.NewLine);
        Console.WriteLine(line);
    }
    static int Main(string[] args){
        int seconds=args.Length==1 && args[0]=="drive"?1800:10;
        IntPtr props=Blank(2048),lf=Blank(512),ptr=M.StringToHGlobalUni(name);
        ulong session=0,reader=ulong.MaxValue;
        bool started=false;
        Thread pump=null;
        try {
            if(!Connected())throw new Exception("Expected CH340 on COM1 at port 4 not found");
            Status("Starting");
            M.WriteInt32(props,0,2048); M.WriteInt32(props,40,1); M.WriteInt32(props,44,0x20000);
            M.WriteInt32(props,48,64);M.WriteInt32(props,52,8);M.WriteInt32(props,56,48);
            M.WriteInt32(props,64,0x100);M.WriteInt32(props,68,1);M.WriteInt32(props,116,120);
            Check(StartTraceW(out session,name,props),"StartTrace");started=true;
            M.WriteIntPtr(lf,8,ptr);M.WriteInt32(lf,28,0x10000100);
            M.WriteIntPtr(lf,424,M.GetFunctionPointerForDelegate(callback));
            reader=OpenTraceW(lf);
            if(reader==ulong.MaxValue)throw new System.ComponentModel.Win32Exception(M.GetLastWin32Error());
            
            pump=new Thread(delegate(){uint rc=ProcessTrace(new[]{reader},1,IntPtr.Zero,IntPtr.Zero);if(rc!=0 && !end)errors++;end=true;});
            pump.IsBackground=true;pump.Start();
            Check(EnableTraceEx2(session,ref provider,1,255,0x8081,0,3000,IntPtr.Zero),"EnableTrace");
            Console.CancelKeyPress+=(s,e)=>{e.Cancel=true;end=true;};
            for(int t=1;t<=seconds&&!end;t++){
                Thread.Sleep(1000);
                if(t%5==0)Status("Sampling");
                if(t==10 && rx==0)break;
                if(t==5 && (dev==0 || pipes.Count==0))break;
                if(t%10==0 && (!Connected() || (log!=null && log.BaseStream.Length>104857600)))break;
                if(File.Exists(Path.Combine(root,"stop-him.flag")))break;
            }
        } catch(Exception e){Status("Failed "+e.Message);errors++;}
        finally{
            if(started){uint rc=ControlTraceW(session,name,props,1);if(rc!=0)Status("StopTrace error "+rc);else Status("Events lost "+M.ReadInt32(props,88));}
            if(reader!=ulong.MaxValue)CloseTrace(reader);
            if(pump!=null)pump.Join(3000);
            end=true;
            if(log!=null)log.Dispose();
            Status("Stopped"); for(int k=26;k<=29;k++)Status("Event "+k+" total="+totals[k]+" matching="+counts[k]);
        }
        return (rx>0&&tx>0&&errors==0)?0:1;
    }
}
