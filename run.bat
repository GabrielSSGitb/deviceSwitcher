@echo off
REM Sobe o DeviceSwitcher inteiro: emulador, agente e app.
REM
REM   run                   emulador + agente em simulacao + app
REM   run -Real             o agente desliga de verdade
REM   run -SemEmulador      usa o celular conectado por USB
REM   run -ComPermissoes    concede as permissoes por adb
powershell -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\run.ps1" %*
