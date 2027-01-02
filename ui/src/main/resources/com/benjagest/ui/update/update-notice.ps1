# UPD-AVISO (2027-01-02) - Aviso en pantalla mientras BENJAGEST se actualiza.
#
# Lo lanza la app justo antes de cerrarse, en la sesion del usuario (el servicio
# corre en la sesion 0 y no puede ensenar ventanas). SOLO INFORMA: no instala,
# no para nada y no reabre la app. Si falla, la actualizacion sigue igual.
#
# Los pasos salen del update.log que escribe el helper del servicio
# (SystemUpdateService.buildHelperScript). Si alli cambian estos textos, aqui
# tambien: 'arranca el helper', 'parando el servicio', 'lanzando msiexec',
# 'msiexec termino', 'ERROR:'.
#
# SOLO ASCII en este fichero: PowerShell 5.1 lee los .ps1 sin BOM como ANSI. Los
# textos con acentos llegan en el JSON, que se lee como UTF-8.
param([Parameter(Mandatory = $true)][string]$Config)

$ErrorActionPreference = 'Stop'
$cfg = [IO.File]::ReadAllText($Config, [Text.Encoding]::UTF8) | ConvertFrom-Json
Remove-Item -LiteralPath $Config -ErrorAction SilentlyContinue

Add-Type -AssemblyName PresentationFramework, PresentationCore, WindowsBase, System.Windows.Forms

[xml]$xaml = @'
<Window xmlns="http://schemas.microsoft.com/winfx/2006/xaml/presentation"
        xmlns:x="http://schemas.microsoft.com/winfx/2006/xaml"
        WindowStyle="None" ResizeMode="NoResize" AllowsTransparency="True" Background="Transparent"
        ShowInTaskbar="False" ShowActivated="False" Topmost="True"
        WindowStartupLocation="Manual" Left="-10000" Top="-10000"
        Width="450" SizeToContent="Height" FontFamily="Segoe UI">
  <Border Background="#ffffff" BorderBrush="#dbe3ef" BorderThickness="1" CornerRadius="12" Margin="12" Padding="18">
    <Border.Effect><DropShadowEffect BlurRadius="14" ShadowDepth="2" Opacity="0.25"/></Border.Effect>
    <Grid>
      <Grid.ColumnDefinitions><ColumnDefinition Width="Auto"/><ColumnDefinition Width="*"/></Grid.ColumnDefinitions>
      <Image x:Name="Logo" Width="44" Height="44" Margin="0,2,16,0" VerticalAlignment="Top"/>
      <StackPanel Grid.Column="1">
        <TextBlock x:Name="Title" FontSize="15" FontWeight="SemiBold" Foreground="#0f172a" TextWrapping="Wrap"/>
        <TextBlock x:Name="Step" FontSize="13" Foreground="#334155" Margin="0,6,0,0" TextWrapping="Wrap"/>
        <ProgressBar x:Name="Bar" Height="8" Maximum="100" Margin="0,10,0,0" Foreground="#0aa6a6" Background="#dbe7f4" BorderThickness="0"/>
        <TextBlock x:Name="Count" FontSize="12" Foreground="#64748b" Margin="0,6,0,0"/>
        <TextBlock x:Name="Hint" FontSize="12" Foreground="#64748b" Margin="0,8,0,0" TextWrapping="Wrap"/>
      </StackPanel>
    </Grid>
  </Border>
</Window>
'@
$win = [Windows.Markup.XamlReader]::Load((New-Object System.Xml.XmlNodeReader $xaml))
$ui = @{}
foreach ($n in 'Logo', 'Title', 'Step', 'Bar', 'Count', 'Hint') { $ui[$n] = $win.FindName($n) }

$win.Title = $cfg.title
$ui.Title.Text = $cfg.title
$ui.Hint.Text = $cfg.hint
if ($cfg.logo -and (Test-Path -LiteralPath $cfg.logo)) {
    try {
        $bmp = New-Object Windows.Media.Imaging.BitmapImage
        $bmp.BeginInit()
        $bmp.CacheOption = 'OnLoad'
        $bmp.UriSource = New-Object Uri $cfg.logo
        $bmp.EndInit()
        $ui.Logo.Source = $bmp
    } catch { }
}

# La pantalla donde estaba BENJAGEST (la app espera a que estemos listos antes
# de cerrarse, asi que su ventana aun existe).
$screen = [System.Windows.Forms.Screen]::PrimaryScreen
try {
    $h = (Get-Process -Id $cfg.appPid).MainWindowHandle
    if ($h -ne [IntPtr]::Zero) { $screen = [System.Windows.Forms.Screen]::FromHandle($h) }
} catch { }

function Set-Corner {
    $src = [Windows.PresentationSource]::FromVisual($win)
    if (-not $src) { return }
    $m = $src.CompositionTarget.TransformFromDevice
    $wa = $screen.WorkingArea
    $p = $m.Transform((New-Object Windows.Point $wa.Right, $wa.Bottom))
    $win.Left = $p.X - $win.ActualWidth - 8
    $win.Top = $p.Y - $win.ActualHeight - 8
}

$script:started = Get-Date
$script:mayClose = $false
$script:step = 0
$script:doneAt = $null    # cuando termino bien la instalacion
$script:closeAt = $null   # cuando se cierra un mensaje final

function Set-Step([int]$n) {
    if ($n -le $script:step) { return }
    $script:step = $n
    $ui.Step.Text = $cfg.steps[$n - 1]
    $to = @(10, 30, 60, 90)[$n - 1]
    $anim = New-Object Windows.Media.Animation.DoubleAnimation $to, ([Windows.Duration][TimeSpan]::FromMilliseconds(600))
    $ui.Bar.BeginAnimation([Windows.Controls.ProgressBar]::ValueProperty, $anim)
}

function Show-Final([string]$title, [string]$text) {
    $ui.Title.Text = $title
    $ui.Step.Text = $text
    $ui.Bar.Visibility = 'Collapsed'
    $ui.Count.Visibility = 'Collapsed'
    $ui.Hint.Visibility = 'Collapsed'
    $script:closeAt = (Get-Date).AddSeconds($cfg.finalSeconds)
}

# Lo que el helper lleva escrito de ESTA actualizacion. El log es acumulativo:
# sin mirar la fecha, al empezar se leeria el final de la anterior.
function Read-CurrentLog {
    try {
        $fs = New-Object IO.FileStream $cfg.log, 'Open', 'Read', 'ReadWrite, Delete'
        try {
            $len = [Math]::Min($fs.Length, 16384)
            [void]$fs.Seek(-$len, 'End')
            $text = (New-Object IO.StreamReader $fs).ReadToEnd()
        } finally { $fs.Dispose() }
        $at = $text.LastIndexOf('arranca el helper')
        if ($at -lt 30) { return '' }
        $head = $text.Substring(0, $at)
        $stamp = $head.Substring($head.LastIndexOf('[') + 1, 19)
        $when = [datetime]::ParseExact($stamp, 'yyyy-MM-dd HH:mm:ss', [Globalization.CultureInfo]::InvariantCulture)
        if ($when -lt $script:started.AddSeconds(-30)) { return '' }
        return $text.Substring($at)
    } catch { return '' }
}

function Update-Notice {
    $now = Get-Date
    if ($script:closeAt) {
        if ($now -ge $script:closeAt) { $script:mayClose = $true; $win.Close() }
        return
    }
    $ui.Count.Text = $cfg.count.Replace('{n}', "$($script:step)").Replace('{s}', "$([int]($now - $script:started).TotalSeconds)")

    if ($script:doneAt) {
        # Nos vamos cuando BENJAGEST ya se VE, no cuando arranca su proceso.
        $visible = @(Get-Process -Name $cfg.appProcess -ErrorAction SilentlyContinue |
                Where-Object { $_.MainWindowHandle -ne [IntPtr]::Zero })
        if ($visible.Count -gt 0) { $script:mayClose = $true; $win.Close(); return }
        if (($now - $script:doneAt).TotalSeconds -gt $cfg.openSeconds) { Show-Final $cfg.doneTitle $cfg.doneText }
        return
    }

    $log = Read-CurrentLog
    if ($log.Contains('parando el servicio')) { Set-Step 2 }
    if ($log.Contains('lanzando msiexec')) { Set-Step 3 }

    $code = ''
    if (Test-Path -LiteralPath $cfg.marker) {
        try { $code = "$(Get-Content -LiteralPath $cfg.marker -Raw)".Trim() } catch { }
    }
    if ($code) {
        if ($code -eq '3010') { Show-Final $cfg.rebootTitle $cfg.rebootText }
        elseif ($code -ne '0' -or $log.Contains('ERROR:')) { Show-Final $cfg.failTitle ($cfg.failText.Replace('{code}', $code)) }
        else { Set-Step 4; $script:doneAt = $now }
        return
    }
    if (($now - $script:started).TotalSeconds -gt $cfg.maxSeconds) { Show-Final $cfg.slowTitle $cfg.slowText }
}

# Sin botones ni X, y tampoco Alt+F4: solo se cierra sola.
$win.Add_Closing({ param($s, $e) if (-not $script:mayClose) { $e.Cancel = $true } })
$win.Add_SizeChanged({ Set-Corner })
$win.Add_ContentRendered({
        Set-Corner
        # La app espera esta linea para cerrarse: asi no hay hueco sin aviso.
        [Console]::Out.WriteLine('READY')
        [Console]::Out.Flush()
    })

Set-Step 1
$timer = New-Object Windows.Threading.DispatcherTimer
$timer.Interval = [TimeSpan]::FromMilliseconds(500)
$timer.Add_Tick({ try { Update-Notice } catch { } })
$timer.Start()
Update-Notice
[void]$win.ShowDialog()
