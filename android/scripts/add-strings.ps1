# One-off helper: adds icons and translated strings for the player features (v0.3).
$res = Join-Path (Split-Path -Parent $PSScriptRoot) "app\src\main\res"
$utf8 = New-Object System.Text.UTF8Encoding $false
$q = [char]34

function Icon($name, $body) {
    $text = "<?xml version=${q}1.0${q} encoding=${q}utf-8${q}?>`n<vector xmlns:android=${q}http://schemas.android.com/apk/res/android${q} android:width=${q}24dp${q} android:height=${q}24dp${q} android:viewportWidth=${q}24${q} android:viewportHeight=${q}24${q}>`n$body`n</vector>`n"
    [IO.File]::WriteAllText((Join-Path $res "drawable\ic_$name.xml"), $text, $utf8)
}
function S($d) { "    <path android:pathData=${q}$d${q} android:strokeColor=${q}#FFFFFFFF${q} android:strokeWidth=${q}1.7${q} android:strokeLineCap=${q}round${q} android:strokeLineJoin=${q}round${q} />" }
function F($d) { "    <path android:pathData=${q}$d${q} android:fillColor=${q}#FFFFFFFF${q} />" }

$box = "M6 10.5h12a1.5 1.5 0 0 1 1.5 1.5v7a1.5 1.5 0 0 1-1.5 1.5H6A1.5 1.5 0 0 1 4.5 19v-7A1.5 1.5 0 0 1 6 10.5z"
Icon "lock" ((S $box) + "`n" + (S "M8 10.5V7.5a4 4 0 0 1 8 0v3"))
Icon "unlock" ((S $box) + "`n" + (S "M8 10.5V7.5a4 4 0 0 1 7.7-1.5"))
Icon "loop" (S "M17 3.5l3 3-3 3M4 11.5V10a3.5 3.5 0 0 1 3.5-3.5H20M7 20.5l-3-3 3-3M20 12.5V14a3.5 3.5 0 0 1-3.5 3.5H4")
Icon "pip" ((S "M4.5 5.5h15A1.5 1.5 0 0 1 21 7v10a1.5 1.5 0 0 1-1.5 1.5h-15A1.5 1.5 0 0 1 3 17V7a1.5 1.5 0 0 1 1.5-1.5z") + "`n" + (F "M12.5 11.5h6v4.5h-6z"))
Icon "headphones" ((S "M4.5 14.5V12a7.5 7.5 0 0 1 15 0v2.5") + "`n" + (F "M4.5 14H7v5.5H6A1.5 1.5 0 0 1 4.5 18zM19.5 14H17v5.5h1a1.5 1.5 0 0 0 1.5-1.5z"))
Icon "brightness" ((S "M12 8.5a3.5 3.5 0 1 0 0 7a3.5 3.5 0 1 0 0-7z") + "`n" + (S "M12 3v2M12 19v2M3 12h2M19 12h2M5.6 5.6L7 7M17 17l1.4 1.4M18.4 5.6L17 7M7 17l-1.4 1.4"))
Icon "volume" ((F "M4 9.5h3l4.2-3.6a.6.6 0 0 1 1 .5v11.2a.6.6 0 0 1-1 .5L7 14.5H4a.8.8 0 0 1-.8-.8v-3.4c0-.4.4-.8.8-.8z") + "`n" + (S "M15.5 9.2a4 4 0 0 1 0 5.6M17.9 6.8a7.4 7.4 0 0 1 0 10.4"))
Icon "account" ((S "M12 4.5a3.5 3.5 0 1 0 0 7a3.5 3.5 0 1 0 0-7z") + "`n" + (S "M5 19.5c.6-3.3 3.5-5 7-5s6.4 1.7 7 5"))

# name = English | Ukrainian | German | Spanish | Italian
$data = @'
    section_general     = "General|Загальні|Allgemein|General|Generali"
    section_player       = "Player|Плеєр|Player|Reproductor|Lettore"
    youtube_account      = "YouTube account|Обліковий запис YouTube|YouTube-Konto|Cuenta de YouTube|Account YouTube"
    account_hint         = "For Premium and age-restricted videos|Для Premium і відео з віковим обмеженням|Für Premium und Videos mit Altersbeschränkung|Para Premium y vídeos con restricción de edad|Per Premium e video con limiti di età"
    account_signed_in    = "Signed in|Вхід виконано|Angemeldet|Sesión iniciada|Accesso eseguito"
    account_signed_out   = "Not signed in|Вхід не виконано|Nicht angemeldet|Sin iniciar sesión|Accesso non eseguito"
    sign_in              = "Sign in|Увійти|Anmelden|Iniciar sesión|Accedi"
    sign_out             = "Sign out|Вийти|Abmelden|Cerrar sesión|Esci"
    signed_in_toast      = "Signed in to YouTube|Вхід у YouTube виконано|Bei YouTube angemeldet|Sesión de YouTube iniciada|Accesso a YouTube eseguito"
    background           = "Background playback|Фонове відтворення|Wiedergabe im Hintergrund|Reproducción en segundo plano|Riproduzione in background"
    background_hint      = "Keep playing when the app is minimised or the screen is locked|Грати далі, коли програму згорнуто або екран заблоковано|Weiterspielen, wenn die App minimiert oder der Bildschirm gesperrt ist|Seguir reproduciendo con la app minimizada o la pantalla bloqueada|Continua a riprodurre con l’app ridotta a icona o lo schermo bloccato"
    pip                  = "Picture in picture|Картинка в картинці|Bild im Bild|Imagen en imagen|Picture in picture"
    pip_hint             = "Shrink the video into a small window when you leave the app|Зменшувати відео в маленьке вікно при виході з програми|Video beim Verlassen der App in ein kleines Fenster verkleinern|Reducir el vídeo a una ventana pequeña al salir de la app|Riduci il video in una finestrella quando esci dall’app"
    show_button          = "“%s” button in the player|Кнопка «%s» у плеєрі|Schaltfläche „%s“ im Player|Botón «%s» en el reproductor|Pulsante «%s» nel lettore"
    loop                 = "Repeat|Повтор|Wiederholen|Repetir|Ripeti"
    loop_hint            = "Play the current file again when it ends|Відтворювати поточний файл знову після завершення|Aktuelle Datei nach dem Ende erneut abspielen|Volver a reproducir el archivo actual al terminar|Riproduci di nuovo il file corrente al termine"
    clock                = "Clock and battery|Годинник і заряд батареї|Uhr und Akku|Reloj y batería|Orologio e batteria"
    clock_hint           = "Always shown during playback|Завжди видно під час відтворення|Während der Wiedergabe immer sichtbar|Siempre visibles durante la reproducción|Sempre visibili durante la riproduzione"
    clock_opacity        = "Clock opacity|Прозорість годинника|Deckkraft der Uhr|Opacidad del reloj|Opacità dell’orologio"
    gestures             = "Swipe gestures|Жести свайпом|Wischgesten|Gestos de deslizamiento|Gesti di scorrimento"
    gestures_hint        = "Swipe up or down: brightness on the left, volume on the right|Свайп вгору чи вниз: яскравість зліва, гучність справа|Nach oben oder unten wischen: Helligkeit links, Lautstärke rechts|Desliza arriba o abajo: brillo a la izquierda, volumen a la derecha|Scorri su o giù: luminosità a sinistra, volume a destra"
    swap_gestures        = "Swap gesture sides|Поміняти сторони жестів|Gestenseiten tauschen|Intercambiar lados de los gestos|Scambia i lati dei gesti"
    swap_hint            = "Volume on the left, brightness on the right|Гучність зліва, яскравість справа|Lautstärke links, Helligkeit rechts|Volumen a la izquierda, brillo a la derecha|Volume a sinistra, luminosità a destra"
    seek_step            = "Double-tap seek|Перемотка подвійним дотиком|Spulen per Doppeltipp|Salto con doble toque|Salto con doppio tocco"
    seconds              = "%d s|%d с|%d s|%d s|%d s"
    hold_speed           = "Hold for 2× speed|Утримання для швидкості 2×|Halten für 2-fache Geschwindigkeit|Mantener para velocidad 2×|Tieni premuto per velocità 2×"
    hold_hint            = "Press and hold the screen to play twice as fast|Затисніть екран, щоб відтворювати вдвічі швидше|Bildschirm gedrückt halten, um doppelt so schnell abzuspielen|Mantén pulsada la pantalla para reproducir al doble de velocidad|Tieni premuto lo schermo per riprodurre a velocità doppia"
    lock_controls        = "Lock controls|Заблокувати керування|Steuerung sperren|Bloquear controles|Blocca i controlli"
    unlock               = "Unlock|Розблокувати|Entsperren|Desbloquear|Sblocca"
    volume               = "Volume|Гучність|Lautstärke|Volumen|Volume"
    brightness           = "Brightness|Яскравість|Helligkeit|Brillo|Luminosità"
    player_settings      = "Player settings|Налаштування плеєра|Player-Einstellungen|Ajustes del reproductor|Impostazioni del lettore"
    notification_channel = "Playback|Відтворення|Wiedergabe|Reproducción|Riproduzione"
'@
# (A here-string, because PowerShell reads typographic quotes inside the texts as string delimiters.)
$strings = [ordered]@{}
foreach ($line in ($data -split "`n")) {
    if ($line -match '^\s*(\w+)\s*=\s*.(.*).\s*$') { $strings[$Matches[1]] = $Matches[2] }
}

$dirs = "values", "values-uk", "values-de", "values-es", "values-it"
for ($i = 0; $i -lt 5; $i++) {
    $path = Join-Path $res "$($dirs[$i])\strings.xml"
    $content = [IO.File]::ReadAllText($path)
    $lines = foreach ($name in $strings.Keys) {
        if ($content.Contains("name=${q}$name${q}")) { continue }
        "    <string name=${q}$name${q}>$(($strings[$name] -split '\|')[$i])</string>"
    }
    if ($lines) {
        $content = $content.Replace("</resources>", (($lines -join "`n") + "`n</resources>"))
        [IO.File]::WriteAllText($path, $content, $utf8)
    }
}
"strings and icons added"
