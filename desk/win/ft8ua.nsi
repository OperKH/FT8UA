; Установник FT8UA для Windows x64 (NSIS 3, Unicode). Збирає tools/pack_windows.sh — вручну не запускати.
; Параметри: VER, NVER (числова), STAGE (тека з ft8ua.jar, lib\, runtime\, ft8ua.ico), SIZEKB, OUTFILE.
; Оновлення: той самий setup.exe поверх (також /S — для автооновлення); дані не в теці програми, тож налаштування й журнал лишаються.
; Тека — Program Files\FT8UA (лише латиниця: Java не стартує з кириличного шляху при англійській мові системи).
; Тиха установка: setup.exe /S ; видалення: "C:\Program Files\FT8UA\uninstall.exe" /S
; Дані користувача (%APPDATA%\FT8UA — журнал QSO, налаштування) деінсталятор НЕ видаляє.
Unicode true
ManifestDPIAware true
!include "MUI2.nsh"
!include "x64.nsh"
!include "LogicLib.nsh"

!define APP "FT8UA"
!define UKEY "Software\Microsoft\Windows\CurrentVersion\Uninstall\FT8UA"
!define EXE "$INSTDIR\runtime\bin\FT8UA.exe"
!define ARGS '--enable-native-access=ALL-UNNAMED -jar "$INSTDIR\ft8ua.jar"'
!define AUMID "UARO.FT8UA" ; = WinLook.AUMID (desk/src/ua/ft8ua/desk/WinLook.java)

Name "FT8UA ${VER}"
OutFile "${OUTFILE}"
InstallDir "$PROGRAMFILES64\FT8UA"
RequestExecutionLevel admin
SetCompressor /SOLID lzma
BrandingText "FT8UA ${VER}"
VIProductVersion "${NVER}"
VIAddVersionKey /LANG=0 "ProductName" "FT8UA"
VIAddVersionKey /LANG=0 "FileDescription" "FT8UA — установник"
VIAddVersionKey /LANG=0 "FileVersion" "${VER}"
VIAddVersionKey /LANG=0 "ProductVersion" "${VER}"
VIAddVersionKey /LANG=0 "CompanyName" "UARO"
VIAddVersionKey /LANG=0 "LegalCopyright" "UARO, UT3UTX"

!define MUI_ICON "${STAGE}\ft8ua.ico"
!define MUI_UNICON "${STAGE}\ft8ua.ico"
!define MUI_FINISHPAGE_RUN
!define MUI_FINISHPAGE_RUN_FUNCTION RunApp
!define MUI_PAGE_CUSTOMFUNCTION_LEAVE DirLeave
!insertmacro MUI_PAGE_DIRECTORY ; 27.11 (тестер): тека на вибір; остання частина шляху — завжди FT8UA (DirLeave)
!insertmacro MUI_PAGE_INSTFILES
!insertmacro MUI_PAGE_FINISH
!insertmacro MUI_UNPAGE_CONFIRM
!insertmacro MUI_UNPAGE_INSTFILES
!insertmacro MUI_LANGUAGE "Ukrainian"
!insertmacro MUI_LANGUAGE "English"

LangString BUSY ${LANG_UKRAINIAN} "FT8UA зараз працює. Закрийте програму й натисніть «Повторити»."
LangString BUSY ${LANG_ENGLISH} "FT8UA is running. Close it and press Retry."
LangString NO64 ${LANG_UKRAINIAN} "Потрібна 64-бітна Windows 10 або новіша."
LangString NO64 ${LANG_ENGLISH} "64-bit Windows 10 or newer is required."
LangString WV2 ${LANG_UKRAINIAN} "Встановлення Microsoft Edge WebView2 Runtime (потрібен для вікна FT8UA)…"
LangString WV2 ${LANG_ENGLISH} "Installing Microsoft Edge WebView2 Runtime (required for the FT8UA window)…"
LangString WV2NO ${LANG_UKRAINIAN} "WebView2 Runtime не встановлено — FT8UA підкаже під час запуску."
LangString WV2NO ${LANG_ENGLISH} "WebView2 Runtime was not installed — FT8UA will show how on start."

; ключ Evergreen WebView2 Runtime (документація Microsoft «Distribute your app and the WebView2 Runtime»)
!define WV2KEY "Microsoft\EdgeUpdate\Clients\{F3017226-FE2A-4295-8BDF-00C3A9A7E4C5}"

Function .onInit
  ${IfNot} ${RunningX64}
    MessageBox MB_ICONSTOP "$(NO64)" /SD IDOK
    Abort
  ${EndIf}
  SetRegView 64
  ; 27.11 (тестер): тека на вибір — оновлення (і тихе /S) ставить у ту саму теку (InstallDirRegKey читав би 32-бітний розділ);
  ; /D=… з командного рядка має перевагу (тоді $INSTDIR уже не типовий)
  ReadRegStr $0 HKLM "${UKEY}" "InstallLocation"
  ${If} $0 != ""
  ${AndIf} $INSTDIR == "$PROGRAMFILES64\FT8UA"
    StrCpy $INSTDIR $0
  ${EndIf}
  Call FixDir
FunctionEnd

; Огляд 27.11: шлях, набраний вручну (D:\Apps), — видалення стерло б чужі D:\Apps\lib і runtime. Остання частина — завжди FT8UA.
Function FixDir
  StrCpy $0 $INSTDIR 1 -1
  ${If} $0 == "\"
    StrCpy $INSTDIR $INSTDIR -1
  ${EndIf}
  StrLen $1 $INSTDIR
  IntOp $1 $1 - 6
  StrCpy $0 $INSTDIR "" $1
  ${If} $0 != "\FT8UA"
    StrCpy $INSTDIR "$INSTDIR\FT8UA"
  ${EndIf}
FunctionEnd

Function DirLeave
  Call FixDir
FunctionEnd

Function un.onInit
  SetRegView 64
FunctionEnd

; AppUserModelID ярлика (IPropertyStore, PKEY_AppUserModel_ID) — щоб вікно програми й ярлик були однією кнопкою панелі завдань
Function SetLnkAumid ; $R0 — шлях .lnk
  System::Call 'ole32::CoCreateInstance(g "{00021401-0000-0000-C000-000000000046}", p 0, i 1, g "{000214F9-0000-0000-C000-000000000046}", *p .r1) i .r0'
  ${If} $0 = 0
    System::Call '$1->0(g "{0000010b-0000-0000-C000-000000000046}", *p .r2) i .r0'
    ${If} $0 = 0
      System::Call '$2->5(w R0, i 2) i .r0'
      System::Call '$1->0(g "{886D8EEB-8CF2-4446-8D02-CDBA1DBDCF99}", *p .r3) i .r0'
      ${If} $0 = 0
        System::Call '*(&w64 "${AUMID}") p .r5'
        System::Call '*(&i2 31, &i2 0, &i2 0, &i2 0, p r5, p 0) p .r4'
        System::Call '*(g "{9F4C2855-9F79-4B39-A8D0-E1D42DE1D5F3}", i 5) p .r6'
        System::Call '$3->6(p r6, p r4) i .r0'
        System::Call '$3->7() i .r0'
        System::Call '$3->2()'
        System::Free $4
        System::Free $5
        System::Free $6
        System::Call '$2->6(p 0, i 1) i .r0'
      ${EndIf}
      System::Call '$2->2()'
    ${EndIf}
    System::Call '$1->2()'
  ${EndIf}
FunctionEnd

; test47: без WebView2 Runtime вікна FT8UA немає. Є — нічого не робити; немає — офіційний бутстрапер Microsoft (≈2 МБ) тихо.
; curl.exe є у Windows 10 1803+ і 11; без мережі чи curl — пропустити (програма сама покаже вікно з посиланням).
Function WebView2
  ReadRegStr $0 HKLM "SOFTWARE\WOW6432Node\${WV2KEY}" "pv"
  ${If} $0 == ""
  ${OrIf} $0 == "0.0.0.0"
    ReadRegStr $0 HKCU "Software\${WV2KEY}" "pv"
  ${EndIf}
  ${If} $0 != ""
  ${AndIf} $0 != "0.0.0.0"
    Return
  ${EndIf}
  DetailPrint "$(WV2)"
  StrCpy $1 "$WINDIR\Sysnative\curl.exe"
  ${IfNot} ${FileExists} "$1"
    StrCpy $1 "$SYSDIR\curl.exe"
  ${EndIf}
  Delete "$TEMP\MicrosoftEdgeWebview2Setup.exe"
  nsExec::Exec '"$1" -sSfL --max-time 300 -o "$TEMP\MicrosoftEdgeWebview2Setup.exe" "https://go.microsoft.com/fwlink/p/?LinkId=2124703"'
  Pop $0
  ${If} $0 == 0
  ${AndIf} ${FileExists} "$TEMP\MicrosoftEdgeWebview2Setup.exe"
    ExecWait '"$TEMP\MicrosoftEdgeWebview2Setup.exe" /silent /install' $0
    Delete "$TEMP\MicrosoftEdgeWebview2Setup.exe"
  ${Else}
    StrCpy $0 1
  ${EndIf}
  ${If} $0 != 0
    DetailPrint "$(WV2NO)"
  ${EndIf}
FunctionEnd

; В15: запуск після встановлення — без прав адміністратора: explorer.exe відкриває ярлик від імені користувача
Function RunApp
  Exec '"$WINDIR\explorer.exe" "$SMPROGRAMS\FT8UA.lnk"'
FunctionEnd

; Правила брандмауера: вхідні дозволено лише в приватних мережах (як LAN у програмі), у публічних — заборонено (без запиту Windows)
!macro FW_ADD prog
  nsExec::Exec 'netsh advfirewall firewall add rule name="FT8UA" dir=in action=allow program="${prog}" enable=yes profile=private'
  Pop $0
  nsExec::Exec 'netsh advfirewall firewall add rule name="FT8UA" dir=in action=block program="${prog}" enable=yes profile=public'
  Pop $0
!macroend

Section "FT8UA"
  SetShellVarContext all
  SetOutPath "$INSTDIR"
  ; оновлення поверх: програма має бути закрита (Windows тримає файли)
  ; автооновлення: програма запускає setup.exe /S і виходить — чекаємо до 30 с, поки вона закриється
  ${If} ${FileExists} "${EXE}"
    StrCpy $9 0
  retry:
    ClearErrors
    Delete "${EXE}"
    ${If} ${Errors}
      IntOp $9 $9 + 1
      ${If} $9 < 30
        Sleep 1000
        Goto retry
      ${EndIf}
      StrCpy $9 0
      MessageBox MB_RETRYCANCEL|MB_ICONEXCLAMATION "$(BUSY)" /SD IDCANCEL IDRETRY retry
      Abort
    ${EndIf}
    RMDir /r "$INSTDIR\runtime"
    RMDir /r "$INSTDIR\lib"
  ${EndIf}
  File "${STAGE}\ft8ua.jar"
  ; 21.11 (автор: на панелі задач старий «FT8»): значок під новою назвою — Windows кешує картинку за шляхом файлу,
  ; тож новий шлях дає новий значок одразу; старий файл прибрати
  File "/oname=ft8ua-logo2.ico" "${STAGE}\ft8ua.ico"
  Delete "$INSTDIR\ft8ua.ico"
  Delete "$INSTDIR\ft8ua-logo.ico" ; логотип 0.1.4 (новий файл — нова назва: кеш значків Windows)
  File "${STAGE}\webview.dll"
  File /r "${STAGE}\lib"
  File /r "${STAGE}\runtime"
  WriteUninstaller "$INSTDIR\uninstall.exe"
  ; Огляд 27.11: поза Program Files тека успадкувала б «Змінювати» для всіх користувачів — чужий webview.dll чи jar
  ; запустився б при оновленні з правами адміністратора. Права — як у Program Files: адміністратори й система — усе, інші — читання.
  StrLen $1 "$PROGRAMFILES64\"
  StrCpy $0 $INSTDIR $1
  ${If} $0 != "$PROGRAMFILES64\"
    nsExec::Exec '"$SYSDIR\icacls.exe" "$INSTDIR" /inheritance:r /grant:r *S-1-5-32-544:(OI)(CI)F *S-1-5-18:(OI)(CI)F *S-1-5-32-545:(OI)(CI)RX /T /C /Q'
    Pop $0
  ${EndIf}
  Call WebView2

  ; В15: робоча тека — $INSTDIR (запис лише адміністратору): avaje-webview завантажує webview.dll з поточної теки, а її поклав
  ; установник. Стара робоча тека ProgramData\FT8UA (до 0.1.x — запис для всіх Users): прибрати DLL і tmp, права — як у ProgramData.
  ; Саму теку не видаляємо: перший перезапуск після автооновлення старою версією ще стартує в ній.
  ${If} ${FileExists} "$APPDATA\FT8UA\*.*"
    Delete "$APPDATA\FT8UA\webview.dll"
    RMDir /r "$APPDATA\FT8UA\tmp"
    nsExec::Exec 'icacls "$APPDATA\FT8UA" /reset /T /Q'
    Pop $0
  ${EndIf}
  SetOutPath "$INSTDIR"
  CreateShortcut "$SMPROGRAMS\FT8UA.lnk" "${EXE}" '${ARGS}' "$INSTDIR\ft8ua-logo2.ico" 0 SW_SHOWNORMAL "" "FT8UA ${VER}"
  CreateShortcut "$DESKTOP\FT8UA.lnk" "${EXE}" '${ARGS}' "$INSTDIR\ft8ua-logo2.ico" 0 SW_SHOWNORMAL "" "FT8UA ${VER}"
  StrCpy $R0 "$SMPROGRAMS\FT8UA.lnk"
  Call SetLnkAumid
  StrCpy $R0 "$DESKTOP\FT8UA.lnk"
  Call SetLnkAumid
  System::Call 'shell32::SHChangeNotify(i 0x08000000, i 0, p 0, p 0)' ; оболонка перечитує значки (SHCNE_ASSOCCHANGED)
  nsExec::Exec '"$SYSDIR\ie4uinit.exe" -show'
  Pop $0

  nsExec::Exec 'netsh advfirewall firewall delete rule name="FT8UA"'
  Pop $0
  !insertmacro FW_ADD "$INSTDIR\runtime\bin\FT8UA.exe"
  !insertmacro FW_ADD "$INSTDIR\runtime\bin\javaw.exe"

  WriteRegStr HKLM "${UKEY}" "DisplayName" "FT8UA"
  WriteRegStr HKLM "${UKEY}" "DisplayVersion" "${VER}"
  WriteRegStr HKLM "${UKEY}" "Publisher" "UARO"
  WriteRegStr HKLM "${UKEY}" "DisplayIcon" "$INSTDIR\ft8ua-logo2.ico,0"
  WriteRegStr HKLM "${UKEY}" "InstallLocation" "$INSTDIR"
  WriteRegStr HKLM "${UKEY}" "UninstallString" '"$INSTDIR\uninstall.exe"'
  WriteRegStr HKLM "${UKEY}" "QuietUninstallString" '"$INSTDIR\uninstall.exe" /S'
  WriteRegDWORD HKLM "${UKEY}" "EstimatedSize" ${SIZEKB}
  WriteRegDWORD HKLM "${UKEY}" "NoModify" 1
  WriteRegDWORD HKLM "${UKEY}" "NoRepair" 1
SectionEnd

Section "Uninstall"
  SetShellVarContext all
  ${If} ${FileExists} "${EXE}"
  unretry:
    ClearErrors
    Delete "${EXE}"
    ${If} ${Errors}
      MessageBox MB_RETRYCANCEL|MB_ICONEXCLAMATION "$(BUSY)" /SD IDCANCEL IDRETRY unretry
      Abort
    ${EndIf}
  ${EndIf}
  nsExec::Exec 'netsh advfirewall firewall delete rule name="FT8UA"'
  Pop $0
  Delete "$SMPROGRAMS\FT8UA.lnk"
  Delete "$DESKTOP\FT8UA.lnk"
  RMDir /r "$INSTDIR\runtime"
  RMDir /r "$INSTDIR\lib"
  Delete "$INSTDIR\ft8ua.jar"
  Delete "$INSTDIR\ft8ua-update.jar"
  Delete "$INSTDIR\ft8ua.ico"
  Delete "$INSTDIR\ft8ua-logo.ico"
  Delete "$INSTDIR\ft8ua-logo2.ico"
  Delete "$INSTDIR\webview.dll"
  Delete "$INSTDIR\uninstall.exe"
  SetOutPath "$TEMP" ; поточна тека не може бути $INSTDIR, інакше RMDir не видалить її
  RMDir "$INSTDIR"
  RMDir /r "$APPDATA\FT8UA"   ; ProgramData\FT8UA (старі версії): webview.dll і tmp; дані користувача — у %APPDATA% профілю, їх не чіпаємо
  DeleteRegKey HKLM "${UKEY}"
SectionEnd
