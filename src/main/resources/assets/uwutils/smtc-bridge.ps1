param([switch]$Once)

$ErrorActionPreference = 'Stop'
try {
    [Console]::OutputEncoding = New-Object System.Text.UTF8Encoding $false
} catch {
}

Add-Type -AssemblyName System.Runtime.WindowsRuntime
$null = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager, Windows.Media.Control, ContentType=WindowsRuntime]
$null = [Windows.Media.Control.GlobalSystemMediaTransportControlsSession, Windows.Media.Control, ContentType=WindowsRuntime]
$null = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties, Windows.Media.Control, ContentType=WindowsRuntime]

$asTaskGeneric = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object {
    $_.Name -eq 'AsTask' -and
    $_.IsGenericMethodDefinition -and
    $_.GetParameters().Count -eq 1 -and
    $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1'
})[0]

function Await($WinRtTask, $ResultType) {
    $asTask = $asTaskGeneric.MakeGenericMethod($ResultType)
    $netTask = $asTask.Invoke($null, @($WinRtTask))
    $netTask.Wait(-1) | Out-Null
    $netTask.Result
}

$managerType = [Windows.Media.Control.GlobalSystemMediaTransportControlsSessionManager, Windows.Media.Control, ContentType=WindowsRuntime]
$manager = Await ($managerType::RequestAsync()) $managerType
$epoch = [datetime]'1970-01-01T00:00:00Z'

function Emit($payload) {
    $json = $payload | ConvertTo-Json -Compress -Depth 4
    [Console]::Out.WriteLine($json)
    [Console]::Out.Flush()
}

while ($true) {
    try {
        $session = $null
        $sessions = $manager.GetSessions()
        foreach ($candidate in $sessions) {
            if ($candidate.SourceAppUserModelId -match 'Spotify') {
                if ($null -eq $session) {
                    $session = $candidate
                }
                try {
                    if ($candidate.GetPlaybackInfo().PlaybackStatus.ToString() -eq 'Playing') {
                        $session = $candidate
                        break
                    }
                } catch {
                }
            }
        }

        if ($null -eq $session) {
            Emit ([ordered]@{ active = $false })
        } else {
            $props = Await ($session.TryGetMediaPropertiesAsync()) ([Windows.Media.Control.GlobalSystemMediaTransportControlsSessionMediaProperties])
            $timeline = $session.GetTimelineProperties()
            $playback = $session.GetPlaybackInfo()
            $position = [int64]$timeline.Position.TotalMilliseconds
            if ($position -lt 0) { $position = 0 }
            $duration = [int64]$timeline.EndTime.TotalMilliseconds
            $updated = [int64](($timeline.LastUpdatedTime.UtcDateTime - $epoch).TotalMilliseconds)
            $status = $playback.PlaybackStatus.ToString()
            $title = ''
            $artist = ''
            $album = ''
            if ($null -ne $props.Title) { $title = $props.Title }
            if ($null -ne $props.Artist) { $artist = $props.Artist }
            if ($null -ne $props.AlbumTitle) { $album = $props.AlbumTitle }
            Emit ([ordered]@{
                active     = $true
                title      = $title
                artist     = $artist
                album      = $album
                playing    = ($status -eq 'Playing')
                status     = $status
                positionMs = $position
                durationMs = $duration
                updatedAt  = $updated
            })
        }
    } catch {
        $message = $_.Exception.Message -replace '[\r\n]+', ' '
        $message = $message -replace '"', "'"
        Emit ([ordered]@{ active = $false; error = $message })
    }

    if ($Once) {
        break
    }
    Start-Sleep -Milliseconds 400
}
