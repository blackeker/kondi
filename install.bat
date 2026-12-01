@echo off
setlocal EnableDelayedExpansion
color 0A
title Kondi Hizli Installer ^& Gelistirici Konsolu
set "PACKAGE_NAME=com.myanim.kondi"
set "APK_PATH=app\build\outputs\apk\debug\app-debug.apk"
if not exist "logs" mkdir logs

set "t=%time: =0%"
set "mytime=%t:~0,2%%t:~3,2%"
set "datestr=%date:~10,4%%date:~7,2%%date:~4,2%"
set "BUILD_LOG=logs\buildlog_%datestr%_%mytime%.txt"

:Main
cls
echo  ==================================================================
echo   KONDI GELISMIS YUKLEME ^& YONETIM MERKEZI
echo  ==================================================================
echo  [SYSTEM] Bagli cihazlar taraniyor...
adb start-server >nul 2>&1
set count=0

for /f "skip=1 tokens=1" %%d in ('adb devices') do (
    set "temp_device=%%d"
    if not "!temp_device!"=="" (
        set /a count+=1
        set "dev[!count!]=!temp_device!"
    )
)

if %count% GTR 0 goto :DeviceFound

color 0E
echo.
echo  [UYARI] Bagli ADB cihazi bulunamadi!
echo  ---------------------------------------------------------------
echo   1. Wi-Fi - Kablosuz ADB ile Baglan (IP / Karekod)
echo   2. Mevcut APK Klasorunu Ac
echo   3. Hizli APK Derle (Cihaz Yokken)
echo   4. Yeniden Cihaz Tara
echo   5. Cikis
echo.
set /p "nodev_ans= Seciminiz [1-5]: "
color 0A
if "%nodev_ans%"=="1" goto :WifiConnect
if "%nodev_ans%"=="2" (start "" "app\build\outputs\apk\debug" & goto :Main)
if "%nodev_ans%"=="4" goto :Main
if "%nodev_ans%"=="5" exit
set "BUILD_MODE=APK-Only (Cihaz Yok)"
set "SELECTED_DEVICE=YOK"
goto :BuildOnly

:DeviceFound
if %count%==1 (
    set "SELECTED_DEVICE=!dev[1]!"
) else (
    echo.
    echo  Birden fazla cihaz bulundu:
    for /L %%i in (1,1,%count%) do echo  %%i. !dev[%%i]!
    echo.
    set /p "choice= Cihaz secin [1-%count%]: "
    if "!choice!"=="" set "choice=1"
    for %%i in (!choice!) do set "SELECTED_DEVICE=!dev[%%i]!"
)

set "ADB_CMD=adb -s !SELECTED_DEVICE!"

:Menu
cls
echo.
echo  ==================================================================
echo   HEDEF CIHAZ : !SELECTED_DEVICE!
echo   PAKET ADI   : %PACKAGE_NAME%
echo  ==================================================================
if exist "%APK_PATH%" (
    for %%A in ("%APK_PATH%") do (
        echo   MEVCUT APK  : HAZIR ^(%%~zA bayt, %%~tA^)
    )
) else (
    echo   MEVCUT APK  : HENUZ DERLENMEDI
)
echo  ==================================================================
echo.
echo   1. MEVCUT APK'YI KUR   - [DERLEME YAPMAZ, 1 Saniyede Yukler!]
echo   2. Hizli Derle ^& Kur   - [Sadece Degisenleri Derler, Cok Hizli]
echo   3. Temiz Derle ^& Kur   - [clean assembleDebug + Sifirdan Kur]
echo   4. Sadece APK Olustur  - [Cihaza Kurmadan Hizli APK Uretir]
echo   5. Uygulamayi Baslat   - [Cihazda Zaten Kuruluysa Acar]
echo   6. Uygulamayi Kaldir   - [adb uninstall]
echo   7. LOGCAT Canli Izle   - [Filtreli Anlik Log Akisi]
echo   8. Wi-Fi Kablosuz ADB  - [Karekod / IP ile Kablosuz Baglanti]
echo   9. Yeniden Cihaz Tara
echo   0. Cikis
echo.
echo  ==================================================================
set /p "ans= Seciminiz [0-9]: "

if "%ans%"=="1" goto :DirectInstall
if "%ans%"=="2" goto :UpdateInstall
if "%ans%"=="3" goto :CleanInstall
if "%ans%"=="4" (set "BUILD_MODE=Sadece APK" & goto :BuildOnly)
if "%ans%"=="5" goto :LaunchOnly
if "%ans%"=="6" goto :UninstallOnly
if "%ans%"=="7" goto :Logcat
if "%ans%"=="8" goto :WifiConnect
if "%ans%"=="9" goto :Main
if "%ans%"=="0" exit
goto :Menu

:DirectInstall
cls
echo.
echo  ==================================================================
echo   MEVCUT APK DIREKT KURULUM (Derleme Yok, 1 Saniyede Kurulum)
echo  ==================================================================
echo.
if not exist "%APK_PATH%" (
    color 0E
    echo  [UYARI] Onceden derlenmis APK bulunamadi!
    echo  Hedef dosya: %APK_PATH%
    echo.
    echo  Hemen hizli derleme yapilsin mi? (E/H)
    set /p "dobuild= Secim [E/H]: "
    color 0A
    if /i "!dobuild!"=="E" goto :UpdateInstall
    goto :Menu
)

for %%A in ("%APK_PATH%") do (
    echo  [OK] Mevcut APK: %%~fA
    echo       Boyut: %%~zA bayt ^| Tarih: %%~tA
)
echo.
echo  [1/2] Cihaza gonderiliyor ve kuruluyor (adb install -r)...
%ADB_CMD% install -r "%APK_PATH%" > temp_install.log 2>&1
set "INST_ERR=%ERRORLEVEL%"
type temp_install.log
type temp_install.log >> "%BUILD_LOG%" 2>nul
del temp_install.log 2>nul

if %INST_ERR% NEQ 0 goto :Error
goto :Success

:UpdateInstall
cls
echo.
echo  ==================================================================
echo   HIZLI DERLEME VE KURULUM (--parallel --build-cache -x test)
echo  ==================================================================
echo.
echo  [1/2] Degisiklikler hizli derleniyor...
echo --- FAST BUILD START: %date% %time% --- >> "%BUILD_LOG%" 2>nul
call gradlew.bat assembleDebug -x test -x lint -x lintVitalRelease --parallel --build-cache
set "BUILD_ERR=%ERRORLEVEL%"
if %BUILD_ERR% NEQ 0 goto :Error

echo.
echo  [2/2] Cihaza yukleniyor (adb install -r)...
%ADB_CMD% install -r "%APK_PATH%" > temp_install.log 2>&1
set "INST_ERR=%ERRORLEVEL%"
type temp_install.log
type temp_install.log >> "%BUILD_LOG%" 2>nul
del temp_install.log 2>nul
if %INST_ERR% NEQ 0 goto :Error
goto :Success

:CleanInstall
cls
echo.
echo  ==================================================================
echo   TEMIZ DERLEME VE SIFIRDAN KURULUM
echo  ==================================================================
echo.
echo  [1/3] Eski uygulama cihazdan kaldiriliyor...
%ADB_CMD% uninstall %PACKAGE_NAME% > temp_uninst.log 2>&1
type temp_uninst.log
type temp_uninst.log >> "%BUILD_LOG%" 2>nul
del temp_uninst.log 2>nul

echo.
echo  [2/3] Sifirdan temiz derleniyor (clean assembleDebug)...
echo --- CLEAN BUILD START: %date% %time% --- >> "%BUILD_LOG%" 2>nul
call gradlew.bat clean assembleDebug -x test -x lint -x lintVitalRelease --parallel --build-cache
set "BUILD_ERR=%ERRORLEVEL%"
if %BUILD_ERR% NEQ 0 goto :Error

echo.
echo  [3/3] Yeni APK cihaza kuruluyor...
%ADB_CMD% install "%APK_PATH%" > temp_install.log 2>&1
set "INST_ERR=%ERRORLEVEL%"
type temp_install.log
type temp_install.log >> "%BUILD_LOG%" 2>nul
del temp_install.log 2>nul
if %INST_ERR% NEQ 0 goto :Error
goto :Success

:BuildOnly
cls
if "!BUILD_MODE!"=="" set "BUILD_MODE=Sadece APK"
echo.
echo  ==================================================================
echo   HIZLI APK DERLEME (Cihaza Kurulum Yapilmaz)
echo  ==================================================================
echo.
echo  [!] Gradle hizli assembleDebug calisiyor...
echo --- BUILD ONLY START: %date% %time% --- >> "%BUILD_LOG%" 2>nul
call gradlew.bat assembleDebug -x test -x lint -x lintVitalRelease --parallel --build-cache
set "BUILD_ERR=%ERRORLEVEL%"

if %BUILD_ERR% NEQ 0 goto :Error

echo.
echo  [OK] APK Basariyla Olusturuldu: %APK_PATH%
for %%A in ("%APK_PATH%") do (
    echo       Boyut: %%~zA bayt ^| Tarih: %%~tA
)
echo.
if "!SELECTED_DEVICE!"=="YOK" (
    echo  1. APK Klasorunu Ac
    echo  2. Yeniden Cihaz Tara
    echo  3. Cikis
    set /p "next= Secim: "
    if "!next!"=="1" start "" "app\build\outputs\apk\debug"
    if "!next!"=="2" goto :Main
    if "!next!"=="3" exit
) else (
    echo  1. Simdi Cihaza Kur
    echo  2. APK Klasorunu Ac
    echo  3. Menuye Don
    set /p "next= Secim: "
    if "!next!"=="1" goto :DirectInstall
    if "!next!"=="2" start "" "app\build\outputs\apk\debug"
)
goto :Menu

:LaunchOnly
cls
echo.
echo  [SYSTEM] Uygulama cihazda baslatiliyor...
%ADB_CMD% shell am start -n %PACKAGE_NAME%/%PACKAGE_NAME%.MainActivity >nul 2>&1
%ADB_CMD% shell monkey -p %PACKAGE_NAME% -c android.intent.category.LAUNCHER 1 >nul 2>&1
echo  [OK] Baslatma sinyali gonderildi.
timeout /t 2 /nobreak >nul
goto :Menu

:UninstallOnly
cls
echo.
echo  [SYSTEM] %PACKAGE_NAME% cihazdan kaldiriliyor...
%ADB_CMD% uninstall %PACKAGE_NAME%
pause
goto :Menu

:Logcat
cls
set "mytime=%time: =0%"
set "LOG_PATH=logs\logcat_%date:~10,4%%date:~7,2%%date:~4,2%_%mytime:~0,2%%mytime:~3,2%.txt"
echo.
echo  [INFO] Logcat baslatiliyor... (Otomatik Yeniden Baglanma Aktif)
%ADB_CMD% logcat -c
start "Logcat [Kondi]" powershell -NoExit -Command "& { while ($true) { Write-Host 'Logcat baslatildi...'; %ADB_CMD% logcat -v time | Select-String '%PACKAGE_NAME%' | where { $_ -notmatch 'OpenGLRenderer|unimplemented' } | Tee-Object -FilePath '%LOG_PATH%' -Append; Write-Host 'Baglanti koptu, 2 saniye icinde tekrar baglaniliyor...'; Start-Sleep -Seconds 2 } }"
goto :Menu

:Error
color 0C
echo.
echo  ==================================================================
echo   [HATA] Islem basarisiz oldu!
echo   Detaylar icin: %BUILD_LOG%
echo  ==================================================================
pause
color 0A
goto :Menu

:Success
echo.
echo  ==================================================================
echo   [OK] KURULUM BASARILI! Uygulama Cihazda Baslatiliyor...
echo  ==================================================================
%ADB_CMD% shell am start -n %PACKAGE_NAME%/%PACKAGE_NAME%.MainActivity >nul 2>&1
%ADB_CMD% shell monkey -p %PACKAGE_NAME% -c android.intent.category.LAUNCHER 1 >nul 2>&1
timeout /t 2 /nobreak >nul
echo.
echo  1. Menuye Don
echo  2. Canli Logcat Izle
echo  3. Cikis
set /p "postchoice= Seciminiz [1-3]: "
if "%postchoice%"=="2" goto :Logcat
if "%postchoice%"=="3" exit
goto :Menu

:WifiConnect
cls
echo.
echo  ==================================================================
echo   ADB WI-FI KABLOSUZ HATA AYIKLAMA BAGLANTISI
echo  ==================================================================
echo.
echo   1. Karekod (QR Code) ile Eslestir
echo   2. Manuel IP ve Port ile Baglan (connect)
echo   3. 6 Haneli Kod ile Eslestir (pair)
echo   4. USB uzerinden Wi-Fi Modunu Ac (adb tcpip 5555)
echo   5. Ana Menuye Don
echo.
echo  ==================================================================
set /p "wifichoice= Seciminiz [1-5]: "

if "%wifichoice%"=="1" goto :WifiQr
if "%wifichoice%"=="2" goto :WifiConnectIp
if "%wifichoice%"=="3" goto :WifiPair
if "%wifichoice%"=="4" goto :WifiTcpip
if "%wifichoice%"=="5" goto :Main
goto :WifiConnect

:WifiQr
cls
echo.
echo  ==================================================================
echo   ADB KAREKOD (QR CODE) ILE ESLESTIRME
echo  ==================================================================
echo.
echo  [SYSTEM] Karekod olusturuluyor...

set /a PAIR_CODE=%RANDOM% * 899999 / 32767 + 100000
if exist "scripts\generate_qr.ps1" (
    powershell -ExecutionPolicy Bypass -File "scripts\generate_qr.ps1" -code "%PAIR_CODE%"
    echo  [OK] Karekod tarayicida acildi!
) else (
    echo  [BILGI] scripts\generate_qr.ps1 bulunamadi.
)
echo.
echo  1. Telefonda Ayarlar - Gelistirici Secenekleri - Kablosuz Hata Ayiklama ya gidin.
echo  2. "Karekod simgesiyle cihaz esle" secenegine basip tarayicidaki kodu taratin.
echo.
echo  [SYSTEM] Cihaz baglantisi bekleniyor...
echo  ---------------------------------------------------------------
pause
goto :Main

:WifiConnectIp
echo.
set /p "target_ip= Cihaz IP ve Port Girin (Orn: 192.168.1.50:5555 veya 192.168.1.50:38475): "
if "!target_ip!"=="" goto :WifiConnect
echo.
echo  [SYSTEM] !target_ip! adresine baglaniliyor...
adb connect !target_ip!
echo.
pause
goto :Main

:WifiPair
echo.
set /p "pair_ip= Eslestirme IP ve Port Girin (Orn: 192.168.1.50:41235): "
if "!pair_ip!"=="" goto :WifiConnect
set /p "pair_code= 6 Haneli Eslestirme Kodunu Girin: "
if "!pair_code!"=="" goto :WifiConnect
echo.
echo  [SYSTEM] Eslestiriliyor...
adb pair !pair_ip! !pair_code!
echo.
echo  Simdi baglanti portu ile baglanabilirsiniz.
pause
goto :WifiConnect

:WifiTcpip
echo.
echo  [SYSTEM] USB ile bagli cihaza TCP/IP modu komutu gonderiliyor...
adb tcpip 5555
echo.
echo  [OK] Cihaz 5555 portunda dinlemeye alindi. Simdi USB kablosunu cikarabilirsiniz!
pause
goto :WifiConnect
