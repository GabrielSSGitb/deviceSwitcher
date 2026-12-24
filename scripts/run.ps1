#Requires -Version 5.1
<#
.SYNOPSIS
    Sobe o DeviceSwitcher inteiro: emulador, agente e app.

.PARAMETER Real
    Roda o agente SEM --dry-run. Os comandos de desligar passam a desligar de verdade.

.PARAMETER SemEmulador
    Pula o emulador e usa o aparelho ja conectado por USB.

.PARAMETER ComPermissoes
    Concede as permissoes por adb, pulando os dialogos. Util para demonstracao.
#>
param(
    [switch]$Real,
    [switch]$SemEmulador,
    [switch]$ComPermissoes
)

$ErrorActionPreference = 'Stop'

$Raiz = Split-Path -Parent $PSScriptRoot
$Sdk = Join-Path $env:LOCALAPPDATA 'Android\Sdk'
$Adb = Join-Path $Sdk 'platform-tools\adb.exe'
$Emulador = Join-Path $Sdk 'emulator\emulator.exe'
$Avd = 'DeviceSwitcher_API37'
$Pacote = 'br.edu.deviceswitcher.debug'
$JarAgente = Join-Path $Raiz 'agent-desktop\build\libs\device-switcher-agent.jar'

function Etapa($numero, $texto) {
    Write-Host ''
    Write-Host "[$numero] $texto" -ForegroundColor Cyan
}

function Aviso($texto) { Write-Host "    $texto" -ForegroundColor Yellow }
function Ok($texto) { Write-Host "    $texto" -ForegroundColor Green }
function Erro($texto) { Write-Host "    $texto" -ForegroundColor Red }

function DispositivoConectado {
    $saida = & $Adb devices 2>$null
    $linhas = $saida | Where-Object { $_ -match '\tdevice$' }
    return ($linhas | Measure-Object).Count -gt 0
}

function CentralizarEmulador {
    $tipo = @'
using System;
using System.Runtime.InteropServices;
public struct RECT { public int Left, Top, Right, Bottom; }
public class JanelaEmu {
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  [DllImport("user32.dll")] public static extern bool SetWindowPos(IntPtr h, IntPtr a, int x, int y, int cx, int cy, uint f);
}
'@
    if (-not ('JanelaEmu' -as [type])) { Add-Type -TypeDefinition $tipo }
    Add-Type -AssemblyName System.Windows.Forms

    $janela = Get-Process | Where-Object { $_.MainWindowTitle -like '*Android Emulator*' } | Select-Object -First 1
    if ($null -eq $janela) { return }

    $area = [System.Windows.Forms.Screen]::PrimaryScreen.WorkingArea
    $r = New-Object RECT
    [void][JanelaEmu]::GetWindowRect($janela.MainWindowHandle, [ref]$r)
    $largura = $r.Right - $r.Left
    $altura = $r.Bottom - $r.Top

    # Um celular virtual de 2400 px de altura gera uma janela mais alta que a tela.
    # Encolher proporcionalmente e melhor que centralizar: centralizado, o rodape
    # (onde fica o botao Procurar) ficaria fora da area visivel.
    if ($altura -gt $area.Height) {
        $fator = $area.Height / $altura
        $largura = [int]($largura * $fator)
        $altura = $area.Height
    }

    $x = [Math]::Max($area.X, [int](($area.Width - $largura) / 2) + $area.X)
    $y = [Math]::Max($area.Y, [int](($area.Height - $altura) / 2) + $area.Y)
    # 0x0004 = SWP_NOZORDER (posicao e tamanho aplicados)
    [void][JanelaEmu]::SetWindowPos($janela.MainWindowHandle, [IntPtr]::Zero, $x, $y, $largura, $altura, 0x0004)
    Ok "Janela ${largura}x${altura} posicionada em $x,$y"
}

Write-Host ''
Write-Host '=================================================' -ForegroundColor White
Write-Host '  DeviceSwitcher - subindo o ambiente completo' -ForegroundColor White
Write-Host '=================================================' -ForegroundColor White

# --------------------------------------------------------------- 1. emulador

if ($SemEmulador) {
    Etapa 1 'Emulador: pulado (-SemEmulador)'
    if (-not (DispositivoConectado)) {
        Erro 'Nenhum aparelho conectado. Ligue o cabo USB e habilite a depuracao.'
        exit 1
    }
    Ok 'Aparelho fisico encontrado.'
} else {
    Etapa 1 'Emulador'
    if (DispositivoConectado) {
        Ok 'Ja existe um dispositivo conectado; reaproveitando.'
    } else {
        # swangle: ANGLE + SwiftShader. O modo 'auto' derruba o emulador nesta
        # maquina com "Failed to find ColorBuffer" (driver da Radeon integrada).
        Aviso 'Iniciando o emulador (pode levar ~1 min na primeira vez)...'
        Start-Process -FilePath $Emulador `
            -ArgumentList '-avd', $Avd, '-gpu', 'swangle', '-no-boot-anim', '-netdelay', 'none', '-netspeed', 'full' `
            -WindowStyle Normal

        & $Adb wait-for-device
        $limite = (Get-Date).AddMinutes(5)
        while ((Get-Date) -lt $limite) {
            $pronto = (& $Adb shell getprop sys.boot_completed 2>$null) -replace '\s', ''
            if ($pronto -eq '1') { break }
            Start-Sleep -Seconds 3
        }
        if ($pronto -ne '1') {
            Erro 'O emulador nao terminou de iniciar a tempo.'
            exit 1
        }
        Ok 'Emulador pronto.'
        Start-Sleep -Seconds 2
        CentralizarEmulador
    }
}

# ----------------------------------------------------------------- 2. agente

Etapa 2 'Agente companheiro'

if (-not (Test-Path $JarAgente)) {
    Aviso 'JAR ausente; compilando...'
    & (Join-Path $Raiz 'gradlew.bat') ':agent-desktop:fatJar' -p $Raiz -q
    if (-not $?) { Erro 'Falha ao compilar o agente.'; exit 1 }
}

$emUso = Get-NetTCPConnection -LocalPort 48915 -State Listen -ErrorAction SilentlyContinue
if ($emUso) {
    Ok 'Agente ja esta rodando na porta 48915.'
} else {
    if ($Real) {
        Aviso 'MODO REAL: os comandos de desligar vao desligar este computador.'
        $argumentos = "-jar `"$JarAgente`""
    } else {
        Ok 'Modo simulacao (-Real para valer de verdade).'
        $argumentos = "-jar `"$JarAgente`" --dry-run"
    }
    # Janela propria: e nela que o codigo de pareamento aparece.
    Start-Process -FilePath 'cmd.exe' -ArgumentList '/k', "title Agente DeviceSwitcher && java $argumentos"
    Start-Sleep -Seconds 3
    Ok 'Agente iniciado em uma janela separada - o codigo de pareamento esta la.'
}

# -------------------------------------------------------------------- 3. app

Etapa 3 'Aplicativo'
Aviso 'Compilando e instalando...'
& (Join-Path $Raiz 'gradlew.bat') ':app:installDebug' -p $Raiz -q
if (-not $?) { Erro 'Falha ao instalar o app.'; exit 1 }
Ok 'Instalado.'

if ($ComPermissoes) {
    $permissoes = @(
        'android.permission.ACCESS_LOCAL_NETWORK',
        'android.permission.NEARBY_WIFI_DEVICES',
        'android.permission.BLUETOOTH_SCAN',
        'android.permission.BLUETOOTH_CONNECT'
    )
    foreach ($p in $permissoes) {
        Start-Process -FilePath $Adb -ArgumentList 'shell', 'pm', 'grant', $Pacote, $p `
            -NoNewWindow -Wait -ErrorAction SilentlyContinue
    }
    Ok 'Permissoes concedidas por adb.'
}

# Start-Process evita que a saida de diagnostico do adb (que vai para stderr)
# seja interpretada pelo PowerShell como falha e derrube o script.
Start-Process -FilePath $Adb `
    -ArgumentList 'shell', 'am', 'start', '-n', "$Pacote/br.edu.deviceswitcher.app.MainActivity" `
    -NoNewWindow -Wait
Ok 'App aberto.'

# ------------------------------------------------------------------ resumo

Write-Host ''
Write-Host '=================================================' -ForegroundColor White
Write-Host '  Tudo no ar. No app:' -ForegroundColor White
Write-Host ''
if (-not $ComPermissoes) {
    Write-Host '  1. Toque em "Conceder permissoes" e aceite as quatro'
    Write-Host '  2. Toque em "Procurar" e espere ~12 s'
} else {
    Write-Host '  1. Toque em "Procurar" e espere ~12 s'
}
Write-Host '  3. Abra o computador da lista (10.0.2.2 no emulador)'
Write-Host '  4. "Parear" com o codigo da janela do agente'
Write-Host '  5. "Desligar" e confirme'
Write-Host ''
Write-Host '=================================================' -ForegroundColor White
Write-Host ''
