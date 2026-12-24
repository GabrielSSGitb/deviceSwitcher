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

# Roda o adb e devolve o stdout como texto, sem derrubar o script.
#
# Dois problemas do adb no PowerShell 5.1, resolvidos aqui:
#  1. O adb escreve em stderr (ex.: "* daemon not running"). Com
#     ErrorActionPreference='Stop', qualquer linha de stderr de um .exe vira erro fatal.
#     Baixar o nivel para 'SilentlyContinue' localmente e redirecionar com 2>$null
#     neutraliza isso.
#  2. 'adb start-server' forka um daemon que herda os handles do processo. Redirecionar
#     para ARQUIVO (Start-Process -Wait) trava, porque o -Wait espera o daemon - que
#     nunca sai. Por isso usamos o operador de chamada, que deixa o daemon se desprender
#     normalmente, como num shell comum.
function AdbSaida {
    param([Parameter(ValueFromRemainingArguments = $true)][string[]]$Argumentos)
    $anterior = $ErrorActionPreference
    $ErrorActionPreference = 'SilentlyContinue'
    try {
        (& $Adb @Argumentos 2>$null) | Out-String
    } finally {
        $ErrorActionPreference = $anterior
    }
}

function DispositivoConectado {
    $saida = AdbSaida devices
    return ($saida -split "`n" | Where-Object { $_ -match '\tdevice\s*$' } | Measure-Object).Count -gt 0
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

# Sobe o daemon do adb antes de qualquer consulta, isolando a mensagem "* daemon not
# running" que sairia em stderr na primeira chamada e derrubaria o script.
AdbSaida start-server | Out-Null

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

        AdbSaida wait-for-device | Out-Null
        $limite = (Get-Date).AddMinutes(5)
        while ((Get-Date) -lt $limite) {
            $pronto = (AdbSaida shell getprop sys.boot_completed) -replace '\s', ''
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
    # Nao da para saber o modo de um agente ja rodando so pela porta. Avisa em vez de
    # reaproveitar em silencio - foi o que gerou a confusao do "Simulado:" antes.
    Aviso 'Ja existe um agente rodando na porta 48915 - reaproveitando (modo desconhecido).'
    Aviso 'Para garantir o modo, feche a janela do agente atual e rode de novo.'
} else {
    if ($Real) {
        Aviso 'MODO REAL: "Desligar" vai desligar ESTE computador de verdade.'
        $argumentos = "-jar `"$JarAgente`""
    } else {
        Ok 'Modo simulacao - "Desligar" so registra o comando. Use --real para valer.'
        $argumentos = "-jar `"$JarAgente`" --dry-run"
    }
    # Janela propria: e nela que o banner (e o codigo, no modo seguro) aparece.
    Start-Process -FilePath 'cmd.exe' -ArgumentList '/k', "title Agente DeviceSwitcher && java $argumentos"
    Start-Sleep -Seconds 3
    Ok 'Agente iniciado em uma janela separada.'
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
$passo = 1
if (-not $ComPermissoes) {
    Write-Host "  $passo. Toque em 'Conceder permissoes' e aceite as quatro"; $passo++
}
Write-Host "  $passo. Toque em 'Procurar' e espere ~12 s"; $passo++
Write-Host "  $passo. Abra o computador da lista (10.0.2.2 no emulador)"; $passo++
Write-Host "  $passo. Toque em 'Desligar' e confirme (modo aberto - sem parear)"
Write-Host ''
if ($Real) {
    Write-Host '  ATENCAO: o agente esta em MODO REAL.' -ForegroundColor Red
    Write-Host '  Ao confirmar "Desligar", ESTE computador desliga de verdade -' -ForegroundColor Red
    Write-Host '  junto com o emulador e esta sessao. Salve tudo antes.' -ForegroundColor Red
    Write-Host '  Escolha um aviso previo (10/30/60s); para abortar: shutdown /a' -ForegroundColor Red
} else {
    Write-Host '  (Modo simulacao: "Desligar" so registra o comando na janela do agente.)' -ForegroundColor Yellow
}
Write-Host ''
Write-Host '=================================================' -ForegroundColor White
Write-Host ''
