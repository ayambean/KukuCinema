param([string]$Source)
$tokens=$null; $errors=$null
$ast=[System.Management.Automation.Language.Parser]::ParseFile($Source,[ref]$tokens,[ref]$errors)
if($errors.Count){$errors | ForEach-Object {Write-Output $_.ToString()};exit 1}
Write-Output 'PowerShell installer syntax passed. Native WinForms execution still requires Windows.'
