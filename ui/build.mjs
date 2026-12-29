import {build} from 'esbuild'
import {execFileSync} from 'node:child_process'
import {writeFileSync} from 'node:fs'
const css = execFileSync('node_modules/.bin/tailwindcss',['-i','style.css','--minify'],{encoding:'utf8'})
const result = await build({entryPoints:['home.tsx'], bundle:true, minify:true, jsx:'automatic',
  target:'chrome90',write:false,legalComments:'inline',define:{'process.env.NODE_ENV':'"production"'}})
const script=result.outputFiles[0].text.replaceAll('</script','<\\/script')
writeFileSync('../app/src/main/res/raw/aster_glass.html',`<!doctype html>
<meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; img-src data:; base-uri 'none'; form-action 'none'">
<title>Vela</title><style>${css}</style><div id="root"></div><script>${script}</script>`)
