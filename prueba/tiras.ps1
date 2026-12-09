# Genera N tiras horizontales con solape de una foto (aplicando EXIF y un giro extra)
param($archivo, $salidaBase, [int]$giro = 0, [int]$n = 3, [double]$alto = 0.42)
Add-Type -AssemblyName System.Drawing
$img = [System.Drawing.Image]::FromFile((Resolve-Path $archivo))
if ($img.PropertyIdList -contains 0x0112) {
  $v = $img.GetPropertyItem(0x0112).Value[0]
  if ($v -eq 6) { $img.RotateFlip('Rotate90FlipNone') } elseif ($v -eq 3) { $img.RotateFlip('Rotate180FlipNone') } elseif ($v -eq 8) { $img.RotateFlip('Rotate270FlipNone') }
}
if ($giro -eq 90) { $img.RotateFlip('Rotate90FlipNone') } elseif ($giro -eq 180) { $img.RotateFlip('Rotate180FlipNone') } elseif ($giro -eq 270) { $img.RotateFlip('Rotate270FlipNone') }
$H = $img.Height; $W = $img.Width
$h = [int]($H * $alto)
$paso = if ($n -gt 1) { [int](($H - $h) / ($n - 1)) } else { 0 }
for ($i = 0; $i -lt $n; $i++) {
  $y = $i * $paso
  $e = [Math]::Min(1.0, 2000 / $W)
  $bmp = New-Object System.Drawing.Bitmap ([int]($W * $e)), ([int]($h * $e))
  $g = [System.Drawing.Graphics]::FromImage($bmp); $g.InterpolationMode = 'HighQualityBicubic'
  $g.DrawImage($img, (New-Object System.Drawing.Rectangle 0, 0, $bmp.Width, $bmp.Height), (New-Object System.Drawing.Rectangle 0, $y, $W, $h), 'Pixel')
  $bmp.Save("$salidaBase-$i.jpg", [System.Drawing.Imaging.ImageFormat]::Jpeg)
  $g.Dispose(); $bmp.Dispose()
}
$img.Dispose()
