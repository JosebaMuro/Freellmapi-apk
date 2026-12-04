@echo off
rem Starts FreeLLMAPI. The API answers on http://127.0.0.1:3001/v1 and the
rem dashboard on http://127.0.0.1:3001/ while this window stays open.
title FreeLLMAPI
cd /d "%~dp0"
"%~dp0node\node.exe" --no-warnings=ExperimentalWarning "%~dp0launcher.mjs" %*
if errorlevel 1 pause
