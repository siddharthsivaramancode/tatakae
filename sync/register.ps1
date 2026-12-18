# Runs sync.cmd every 3 hours while you are logged on. No admin rights, no window.
$ErrorActionPreference = 'Stop'
$script = Join-Path $PSScriptRoot 'sync.cmd'
$action = New-ScheduledTaskAction -Execute "$env:SystemRoot\System32\conhost.exe" `
    -Argument "--headless `"$env:SystemRoot\System32\cmd.exe`" /c `"$script`"" -WorkingDirectory $PSScriptRoot
$trigger = New-ScheduledTaskTrigger -Once -At (Get-Date).AddMinutes(2) -RepetitionInterval (New-TimeSpan -Hours 3)
$principal = New-ScheduledTaskPrincipal -UserId "$env:USERDOMAIN\$env:USERNAME" -LogonType Interactive -RunLevel Limited
$settings = New-ScheduledTaskSettingsSet -StartWhenAvailable -AllowStartIfOnBatteries -DontStopIfGoingOnBatteries `
    -MultipleInstances IgnoreNew -ExecutionTimeLimit (New-TimeSpan -Minutes 15)
Register-ScheduledTask -TaskName 'Tatakae Sync' -Description 'Plans the Tatakae app from Claude chats.' `
    -Action $action -Trigger $trigger -Principal $principal -Settings $settings -Force | Out-Null
'Registered "Tatakae Sync". First run in 2 minutes, then every 3 hours.'
