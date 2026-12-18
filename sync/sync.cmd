@echo off
setlocal
cd /d "%~dp0"
if not exist data mkdir data
set "PYTHONIOENCODING=utf-8"
set "LOG=data\sync.log"
if exist "%LOG%" for %%F in ("%LOG%") do if %%~zF GTR 500000 move /y "%LOG%" "%LOG%.old" >nul
set "PY=python"
where uv >nul 2>nul && set "PY=uv run --no-project python"
rem When the user paused the app, nothing here runs either.
%PY% push.py --paused >>"%LOG%" 2>&1 && exit /b 0
%PY% collect.py >>"%LOG%" 2>&1 && %PY% plan.py >>"%LOG%" 2>&1
rem A plan that could not be delivered last time still goes out when this run made none.
%PY% push.py >>"%LOG%" 2>&1
