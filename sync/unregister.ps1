$task = Get-ScheduledTask -TaskName 'Tatakae Sync' -ErrorAction SilentlyContinue
if ($task) {
    Unregister-ScheduledTask -TaskName 'Tatakae Sync' -Confirm:$false
    'Removed "Tatakae Sync".'
} else {
    'The task "Tatakae Sync" is not registered.'
}
