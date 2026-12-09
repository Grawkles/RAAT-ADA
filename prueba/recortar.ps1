param($archivo, [int]$x, [int]$y, [int]$w, [int]$h, $salida, [int]$giro = 0)
Add-Type -AssemblyName System.Drawing
$img = [System.Drawing.Image]::FromFile((Resolve-Path $archivo))
if ($giro -eq 90) { $img.RotateFlip('Rotate90FlipNone') } elseif ($giro -eq 270) { $img.RotateFlip('Rotate270FlipNone') } elseif ($giro -eq 180) { $img.RotateFlip('Rotate180FlipNone') }
$bmp = New-Object System.Drawing.Bitmap $w, $h
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.DrawImage($img, (New-Object System.Drawing.Rectangle 0,0,$w,$h), (New-Object System.Drawing.Rectangle $x,$y,$w,$h), 'Pixel')
$bmp.Save($salida, [System.Drawing.Imaging.ImageFormat]::Jpeg)
$g.Dispose(); $bmp.Dispose(); $img.Dispose()
