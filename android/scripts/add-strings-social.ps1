$res = Join-Path (Split-Path -Parent $PSScriptRoot) "app\src\main\res"
$utf8 = New-Object System.Text.UTF8Encoding $false
$q = [char]34
$data = @'
comments             = Comments|Коментарі|Kommentare|Comentarios|Commenti
chat                 = Chat|Чат|Chat|Chat|Chat
comments_loading     = Loading comments…|Завантажую коментарі…|Kommentare werden geladen …|Cargando comentarios…|Caricamento dei commenti…
comments_empty       = No comments|Коментарів немає|Keine Kommentare|No hay comentarios|Nessun commento
comments_failed      = Comments could not be loaded|Не вдалося завантажити коментарі|Kommentare konnten nicht geladen werden|No se han podido cargar los comentarios|Impossibile caricare i commenti
chat_loading         = Connecting to the chat…|Підключаюсь до чату…|Verbindung zum Chat …|Conectando al chat…|Connessione alla chat…
chat_empty           = No messages yet|Повідомлень ще немає|Noch keine Nachrichten|Aún no hay mensajes|Ancora nessun messaggio
chat_replay_empty    = No messages at this point of the video|На цьому моменті відео повідомлень немає|An dieser Stelle des Videos keine Nachrichten|No hay mensajes en este punto del vídeo|Nessun messaggio in questo punto del video
chat_failed          = The chat is not available|Чат недоступний|Der Chat ist nicht verfügbar|El chat no está disponible|La chat non è disponibile
pinned               = Pinned|Закріплено|Angeheftet|Fijado|Fissato
comments_setting     = YouTube comments|Коментарі YouTube|YouTube-Kommentare|Comentarios de YouTube|Commenti di YouTube
comments_setting_hint = Read comments under YouTube videos (button in the player)|Читати коментарі під відео YouTube (кнопка в плеєрі)|Kommentare unter YouTube-Videos lesen (Schaltfläche im Player)|Leer los comentarios de los vídeos de YouTube (botón en el reproductor)|Leggi i commenti sotto i video di YouTube (pulsante nel lettore)
chat_setting         = Stream chat|Чат трансляцій|Stream-Chat|Chat de directos|Chat delle dirette
chat_setting_hint    = Chat of YouTube streams and their recordings, Twitch live|Чат трансляцій YouTube та їх записів, Twitch наживо|Chat von YouTube-Streams und deren Aufzeichnungen, Twitch live|Chat de directos de YouTube y sus grabaciones, Twitch en directo|Chat delle dirette YouTube e delle loro registrazioni, Twitch in diretta
show_social          = Comments and chat|Коментарі та чат|Kommentare und Chat|Comentarios y chat|Commenti e chat
'@
$strings = [ordered]@{}
foreach ($line in ($data -split "`n")) { if ($line -match '^\s*(\w+)\s*=\s*(.*?)\s*$') { $strings[$Matches[1]] = $Matches[2] } }
$dirs = "values", "values-uk", "values-de", "values-es", "values-it"
for ($i = 0; $i -lt 5; $i++) {
    $path = Join-Path $res "$($dirs[$i])\strings.xml"
    $content = [IO.File]::ReadAllText($path)
    $lines = foreach ($name in $strings.Keys) {
        if ($content.Contains("name=${q}$name${q}")) { continue }
        "    <string name=${q}$name${q}>$(($strings[$name] -split '\|')[$i])</string>"
    }
    if ($lines) { [IO.File]::WriteAllText($path, $content.Replace("</resources>", (($lines -join "`n") + "`n</resources>")), $utf8) }
}
"social strings added"
