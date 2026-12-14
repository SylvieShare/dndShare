// Standalone Basis Universal transcoder. No WebGL context is required.
(() => {
  let module
  async function load() {
    const script = document.createElement('script')
    script.src = new URL('basis_transcoder.js',document.baseURI).href
    await new Promise((ok,fail) => {
      script.onload = ok
      script.onerror = fail
      document.head.appendChild(script)
    })
    const basis = await window.BASIS({locateFile: name => new URL(name,document.baseURI).href})
    basis.initializeBasis()
    return basis
  }
  window.dndDecodeBasis = async (input,level,width,height) => {
    if (width<1 || height<1 || width>1024 || height>1024 || level<0 || level>13) return ''
    let file
    try {
      const basis = await (module ||= load())
      const raw = atob(input)
      const bytes = new Uint8Array(raw.length)
      for (let i=0;i<raw.length;i++) bytes[i]=raw.charCodeAt(i)
      file = new basis.KTX2File(bytes)
      if (!file.isValid() || file.getFaces()!==1 || file.getLayers()>1 || level>=file.getLevels() ||
          Math.max(1,file.getWidth()>>level)!==width || Math.max(1,file.getHeight()>>level)!==height) return ''
      const rgba32 = 13
      const length = width*height*4
      if (file.getImageTranscodedSizeInBytes(level,0,0,rgba32)!==length || !file.startTranscoding()) return ''
      const rgba = new Uint8Array(length)
      if (!file.transcodeImage(rgba,level,0,0,rgba32,0,-1,-1)) return ''
      let output = ''
      for (let i=0;i<length;i+=16384) output += String.fromCharCode(...rgba.subarray(i,i+16384))
      return btoa(output)
    } catch {
      return ''
    } finally {
      if (file) { file.close();file.delete() }
    }
  }
})()
