@echo off

REM Usage:
REM   resolver.bat                start the resolver
REM   resolver.bat --local        one machine only: free port, opens the operator view in a browser
REM   resolver.bat --help         list every option

SET PORT=8002
SET CONFIG_DIR=config
SET CREDS_FILE=creds.json

REM Leave empty to let anyone who opens /host drive the resolving.
SET HOST_PASSWORD=

REM Leave empty to let anyone who opens / watch the resolving.
SET VIEW_PASSWORD=

REM Set when a reverse proxy serves this app under a prefix, e.g. /resolver. The proxy has to
REM pass the prefix through; see examples/nginx_site.conf.
SET BASE_PATH=

SET EXTRA_ARGS=
IF "%~1"=="" (
    SET EXTRA_ARGS=--port=%PORT%
    IF NOT "%HOST_PASSWORD%"=="" (
        SET EXTRA_ARGS=%EXTRA_ARGS% --host-password=%HOST_PASSWORD%
    )
    IF NOT "%VIEW_PASSWORD%"=="" (
        SET EXTRA_ARGS=%EXTRA_ARGS% --view-password=%VIEW_PASSWORD%
    )
    IF NOT "%BASE_PATH%"=="" (
        SET EXTRA_ARGS=%EXTRA_ARGS% --base-path=%BASE_PATH%
    )
)

java -jar resolver.jar ^
    %EXTRA_ARGS% ^
    --config-directory=%CONFIG_DIR% ^
    --creds=%CREDS_FILE% ^
    %*
