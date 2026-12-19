param([string]$outBase, [string]$deviceId = "")
# SCAN-1 - BENJAGEST: escanea UNA pagina con el escaner de Windows (WIA).
# Si llega $deviceId (paginas 2, 3...) se usa ese escaner sin volver a preguntar.
# Salida (ultima linea): OK|<ruta imagen>|<deviceId> | CANCELLED | NO_SCANNER | ERROR|<mensaje>
$ErrorActionPreference = 'Stop'

# Las ventanas de WIA no tienen "dueno": sin esto salian DETRAS de BENJAGEST
# y en el otro monitor. Un hilo vigila las ventanas de este proceso y, en
# cuanto aparece una nueva, la centra en la pantalla donde esta el raton y
# la trae al frente.
Add-Type -TypeDefinition @"
using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;
using System.Threading;
public static class BgScanWindows {
    delegate bool EnumProc(IntPtr h, IntPtr l);
    [StructLayout(LayoutKind.Sequential)] struct RECT { public int L, T, R, B; }
    [StructLayout(LayoutKind.Sequential)] struct POINT { public int X, Y; }
    [StructLayout(LayoutKind.Sequential)] struct MONITORINFO { public int cbSize; public RECT rcMonitor; public RECT rcWork; public uint dwFlags; }
    [DllImport("user32.dll")] static extern bool EnumWindows(EnumProc cb, IntPtr l);
    [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr h, out uint pid);
    [DllImport("user32.dll")] static extern bool IsWindowVisible(IntPtr h);
    [DllImport("user32.dll")] static extern bool SetForegroundWindow(IntPtr h);
    [DllImport("user32.dll")] static extern bool BringWindowToTop(IntPtr h);
    [DllImport("user32.dll")] static extern bool ShowWindow(IntPtr h, int cmd);
    [DllImport("user32.dll")] static extern bool GetWindowRect(IntPtr h, out RECT r);
    [DllImport("user32.dll")] static extern bool SetWindowPos(IntPtr h, IntPtr after, int x, int y, int cx, int cy, uint flags);
    [DllImport("user32.dll")] static extern bool GetCursorPos(out POINT p);
    [DllImport("user32.dll")] static extern IntPtr MonitorFromPoint(POINT p, uint flags);
    [DllImport("user32.dll")] static extern bool GetMonitorInfo(IntPtr m, ref MONITORINFO mi);
    public static void Start() {
        uint me = (uint)System.Diagnostics.Process.GetCurrentProcess().Id;
        POINT cur; GetCursorPos(out cur);
        MONITORINFO mi = new MONITORINFO(); mi.cbSize = Marshal.SizeOf(typeof(MONITORINFO));
        bool haveMon = GetMonitorInfo(MonitorFromPoint(cur, 2), ref mi);
        HashSet<IntPtr> seen = new HashSet<IntPtr>();
        Thread t = new Thread(() => {
            for (int i = 0; i < 6000; i++) {
                EnumWindows((h, l) => {
                    uint pid; GetWindowThreadProcessId(h, out pid);
                    if (pid == me && IsWindowVisible(h) && !seen.Contains(h)) {
                        seen.Add(h);
                        RECT r;
                        if (haveMon && GetWindowRect(h, out r)) {
                            int w = r.R - r.L, hh = r.B - r.T;
                            int x = mi.rcWork.L + Math.Max(0, ((mi.rcWork.R - mi.rcWork.L) - w) / 2);
                            int y = mi.rcWork.T + Math.Max(0, ((mi.rcWork.B - mi.rcWork.T) - hh) / 2);
                            SetWindowPos(h, IntPtr.Zero, x, y, 0, 0, 0x0001 | 0x0004);
                        }
                        ShowWindow(h, 9);
                        BringWindowToTop(h);
                        SetForegroundWindow(h);
                    }
                    return true;
                }, IntPtr.Zero);
                Thread.Sleep(250);
            }
        });
        t.IsBackground = true;
        t.Start();
    }
}
"@

try {
    $dm = New-Object -ComObject WIA.DeviceManager
    $scanners = @($dm.DeviceInfos | Where-Object { $_.Type -eq 1 })
    if ($scanners.Count -eq 0) { Write-Output 'NO_SCANNER'; exit 3 }
    [BgScanWindows]::Start()
    $dlg = New-Object -ComObject WIA.CommonDialog
    $dev = $null
    if ($deviceId -ne '') {
        $info = @($dm.DeviceInfos | Where-Object { $_.DeviceID -eq $deviceId }) | Select-Object -First 1
        if ($info -ne $null) { $dev = $info.Connect() }
    }
    if ($dev -eq $null) {
        # ShowSelectDevice(escaner, AlwaysSelectDevice, CancelError): con un
        # solo escaner no pregunta; con varios, Windows deja elegir.
        $dev = $dlg.ShowSelectDevice(1, $false, $false)
        if ($dev -eq $null) { Write-Output 'CANCELLED'; exit 2 }
    }
    # Ventana del driver con sus opciones (color/grises, resolucion, vista previa).
    # ShowSelectItems(Device, Intent=grises, Bias, SingleSelect, UseCommonUI, CancelError)
    $items = $dlg.ShowSelectItems($dev, 2, 0, $true, $true, $false)
    if ($items -eq $null -or $items.Count -lt 1) { Write-Output 'CANCELLED'; exit 2 }
    $img = $dlg.ShowTransfer($items.Item(1), '{B96B3CAE-0728-11D3-9D7B-0000F81EF32E}', $false)
    if ($img -eq $null) { Write-Output 'CANCELLED'; exit 2 }
    $path = $outBase + '.' + $img.FileExtension
    if (Test-Path $path) { Remove-Item $path -Force }
    $img.SaveFile($path)
    Write-Output ('OK|' + $path + '|' + $dev.DeviceID)
} catch {
    Write-Output ('ERROR|' + $_.Exception.Message)
    exit 1
}
