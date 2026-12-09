# Copia las fotos de referencia reducidas a 2000 px (igual que la app) en .\reducidas
Add-Type -AssemblyName System.Drawing
$origen = Join-Path $PSScriptRoot "..\.."
$destino = Join-Path $PSScriptRoot "reducidas"
New-Item -ItemType Directory -Force $destino | Out-Null
Get-ChildItem $origen -Filter *.jpg | ForEach-Object {
  $img = [System.Drawing.Image]::FromFile($_.FullName)
  $o = $img.PropertyIdList -contains 0x0112
  if ($o) { $v = $img.GetPropertyItem(0x0112).Value[0]; if ($v -eq 6) { $img.RotateFlip('Rotate90FlipNone') } elseif ($v -eq 3) { $img.RotateFlip('Rotate180FlipNone') } elseif ($v -eq 8) { $img.RotateFlip('Rotate270FlipNone') } }
  $e = [Math]::Min(1.0, 2000 / [Math]::Max($img.Width, $img.Height))
  $bmp = New-Object System.Drawing.Bitmap ([int]($img.Width * $e)), ([int]($img.Height * $e))
  $g = [System.Drawing.Graphics]::FromImage($bmp); $g.InterpolationMode = 'HighQualityBicubic'
  $g.DrawImage($img, 0, 0, $bmp.Width, $bmp.Height)
  $codec = [System.Drawing.Imaging.ImageCodecInfo]::GetImageEncoders() | Where-Object { $_.MimeType -eq 'image/jpeg' }
  $p = New-Object System.Drawing.Imaging.EncoderParameters 1
  $p.Param[0] = New-Object System.Drawing.Imaging.EncoderParameter ([System.Drawing.Imaging.Encoder]::Quality), 85L
  $bmp.Save((Join-Path $destino $_.Name), $codec, $p)
  $g.Dispose(); $bmp.Dispose(); $img.Dispose()
}
