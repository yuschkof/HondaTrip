using System;
using System.IO;
using System.Diagnostics;
using System.Text.RegularExpressions;
using System.Threading;

class HimUSB {
    static readonly string folder = AppDomain.CurrentDomain.BaseDirectory;
    static readonly string prefix=Path.Combine(folder,"iShift-"+DateTime.Now.ToString("yyyyMMdd-HHmmss"));
    static readonly string exe=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ProgramFiles),"USBPcap","USBPcapCMD.exe");
    static void Note(string s){File.AppendAllText(prefix+".log",DateTime.Now.ToString("T")+" "+s+Environment.NewLine);}
    static Process Start(string args,bool read){
        var si=new ProcessStartInfo(exe,args){CreateNoWindow=true,UseShellExecute=false,RedirectStandardInput=true,RedirectStandardOutput=read,RedirectStandardError=true,WorkingDirectory=Path.GetDirectoryName(exe)};
        return Process.Start(si);
    }
    static string Address(){
        using(var p=Start(@"--extcap-config --extcap-interface \\.\USBPcap1",true)){
            string config=p.StandardOutput.ReadToEnd();p.WaitForExit();
            var m=Regex.Matches(config,@"(?im)^value \{arg=99\}\{value=(\d+)\}\{display=\[\1\] USB-SERIAL CH340(?: \(COM1\))?\}\{enabled=true\}");
            if(p.ExitCode!=0||m.Count!=1)throw new Exception("Expected exactly one USB-SERIAL CH340 on USBPcap1");
            return m[0].Groups[1].Value;
        }
    }
    static int Main(string[] args){
        try {
            int seconds=args.Length==1 && args[0]=="long" ? 1800:(args.Length==1 && args[0]=="test"?45:240);
            string addr=Address(), path=prefix+".pcap";
            Note("CH340 USBPcap1 address="+addr+" duration limit="+seconds);
            using(var output=new FileStream(path,FileMode.CreateNew,FileAccess.Write,FileShare.Read,4096,FileOptions.SequentialScan))
            using(var p=Start(@"-d \\.\USBPcap1 --devices "+addr+" -o -",true)){
                var stream=p.StandardOutput.BaseStream;
                var copy=System.Threading.Tasks.Task.Run(delegate(){
                    var data=new byte[65536];
                    int got;
                    while((got=stream.Read(data,0,data.Length))>0){output.Write(data,0,got);output.Flush();}
                });
                try {
                    for(int t=1;t<=seconds && !p.WaitForExit(1000);t++){
                        if(copy.IsCompleted)break;
                        if(File.Exists(prefix+".stop")||File.Exists(Path.Combine(folder,"stop-usb.flag")))break;
                        if(t%5!=0)continue;
                        long size=File.Exists(path)?new FileInfo(path).Length:0;
                        if(t%15==0||t==5)Note("bytes="+size);
                        if(size>100000000||Address()!=addr)break;
                    }
                } finally {
                    if(!p.HasExited){
                        try{p.StandardInput.WriteLine("q");p.StandardInput.Close();}catch(IOException){}
                        if(!p.WaitForExit(3000)){p.Kill();p.WaitForExit();}
                    }
                    copy.Wait(3000);
                    Note("Stopped "+p.ExitCode+" "+p.StandardError.ReadToEnd());
                }
            }
            return 0;
        }catch(Exception e){Note("Error "+e.Message);return 1;}
    }
}
