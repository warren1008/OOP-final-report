# Keep only this launcher's child processes in a Windows job. Closing the host window also closes them.
if(-not ('SnakeHostJob' -as [type])) {
    Add-Type -TypeDefinition @'
using System;
using System.Runtime.InteropServices;
public sealed class SnakeHostJob : IDisposable {
    [StructLayout(LayoutKind.Sequential)] struct Basic {
        public long processTime, jobTime;
        public uint flags;
        public UIntPtr minWork, maxWork;
        public uint active;
        public UIntPtr affinity;
        public uint priority, scheduling;
    }
    [StructLayout(LayoutKind.Sequential)] struct Io {
        public ulong readCount, writeCount, otherCount, readBytes, writeBytes, otherBytes;
    }
    [StructLayout(LayoutKind.Sequential)] struct Extended {
        public Basic basic;
        public Io io;
        public UIntPtr processMemory, jobMemory, peakProcess, peakJob;
    }
    [DllImport("kernel32.dll", CharSet=CharSet.Unicode, SetLastError=true)]
    static extern IntPtr CreateJobObject(IntPtr attributes, string name);
    [DllImport("kernel32.dll", SetLastError=true)]
    static extern bool SetInformationJobObject(IntPtr job, int info, ref Extended value, uint length);
    [DllImport("kernel32.dll", SetLastError=true)]
    static extern bool AssignProcessToJobObject(IntPtr job, IntPtr process);
    [DllImport("kernel32.dll")] static extern bool CloseHandle(IntPtr handle);
    IntPtr handle;
    public SnakeHostJob() {
        handle=CreateJobObject(IntPtr.Zero,null);
        if(handle==IntPtr.Zero) throw new System.ComponentModel.Win32Exception();
        var value=new Extended(); value.basic.flags=0x2000;
        if(!SetInformationJobObject(handle,9,ref value,(uint)Marshal.SizeOf(typeof(Extended)))) {
            int code=Marshal.GetLastWin32Error();CloseHandle(handle);handle=IntPtr.Zero;
            throw new System.ComponentModel.Win32Exception(code);
        }
    }
    public void Add(System.Diagnostics.Process process) {
        if(!AssignProcessToJobObject(handle,process.Handle)) throw new System.ComponentModel.Win32Exception();
    }
    public void Dispose() {if(handle!=IntPtr.Zero){CloseHandle(handle);handle=IntPtr.Zero;}}
}
'@
}
