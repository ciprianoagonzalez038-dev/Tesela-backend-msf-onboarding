@echo off
cd /d %~dp0
echo Deteniendo ms-onboarding...
docker compose down
echo.
echo Contenedor detenido y eliminado.
pause
