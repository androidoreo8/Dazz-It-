// The public cover URL is also usable by the page hosting the player.
const songs = [
  ['Blue Hour','Isla Rune','blue','#69d6df','#3977a8',84,50,[0,4,5,3,2,5,1,4],[7,9,11,12,9,8,6,7],
    'The boats drift home|You count their lights|A coin of gold|Slips out of sight|We turn the key|The sky turns blue|One quiet hour|For me and you'],
  ['Soft Riot','Kiri Vale','bloom','#ff91a6','#ba304d',94,48,[5,3,0,4,1,3,5,4],[9,7,5,7,11,9,12,11],
    'Button up your coat|Pin the petals on|Take the quiet street|Till the quiet’s gone|Paint the shutters pink|Shake the rafters loose|There’s a little thunder|In your dancing shoes'],
  ['Elliptical','Teo Ives','orbit','#c3a1ff','#593bb1',72,53,[1,2,5,5,3,2,1,4],[5,8,9,12,11,7,8,6],
    'On a silver thread|Round a violet star|I can hear you|Through the dark|All our little signals|Bend and disappear|Turn another corner|And the voice is clear'],
  ['Sun Courier','Aven Ro','dune','#ffbf68','#ca522d',88,46,[3,4,2,5,3,0,4,0],[11,10,7,4,8,7,5,9],
    'Fold the morning sun|In a paper square|Take it past the dunes|I will meet you there|Leave the letter open|Let the daylight run|Gold across your hands|Warm enough for one'],
  ['Canopy','Luca Moss','fern','#81e5ad','#227a67',76,55,[0,1,3,0,5,2,3,4],[7,8,11,9,12,10,8,4],
    'Rain becomes a river|On a single leaf|I can hear it singing|From the ground beneath|Let the branches bend|Let the water fall|In a coat of green|I can hold it all'],
  ['Last Local','Nao Kest','train','#ffabc9','#6251b0',96,52,[5,2,3,4,5,0,1,2],[12,11,8,5,6,8,9,11],
    'Windows in a row|Blinking out of time|I can see the sea|At the end of the line|Keep the seat beside you|Till the lights go low|I am on the platform|With a minute to go'],
].map(([title,artist,file,accent,accent2,bpm,key,chords,notes,words],index) => ({
  index,title,artist,cover:new URL('./covers/'+file+'.svg',import.meta.url).href,
  accent,accent2,bpm,key,chords,notes,lines:words.split('|'),duration:3840/bpm
}))

const clamp = (x,min=0,max=1) => Math.min(max,Math.max(min,x))
const mod = (x,n) => (x%n+n)%n
const time = seconds => Math.floor(seconds/60)+':'+String(Math.floor(seconds%60)).padStart(2,'0')
const decks = {vinyl:'Vinyl',cassette:'Cassette',reel:'Open reel',cd:'CD',dazzle:'Dazzle'}
const pages = ['home','library','settings','draw','player','lyrics']
const full = name => name === 'player' || name === 'lyrics'

// Six original 16-bar pieces. Schedule against the audio clock, including across
// loop boundaries. Retire the entire previous voice group when scrubbing.
function instrument() {
  const ctx = new AudioContext()
  const master = ctx.createGain()
  master.gain.value = .32
  master.connect(ctx.destination)
  const noise = ctx.createBuffer(1,Math.ceil(ctx.sampleRate*.18),ctx.sampleRate)
  const samples = noise.getChannelData(0)
  for (let i=0;i<samples.length;i++) samples[i] = Math.random()*2-1
  let bus,echo,start,next,track

  function voice(wave,hz,when,life,level,attack=.009,send=0) {
    const env = ctx.createGain()
    env.gain.setValueAtTime(0,when)
    env.gain.linearRampToValueAtTime(level,when+attack)
    env.gain.exponentialRampToValueAtTime(.0001,when+life)
    env.connect(bus)
    if (send) env.connect(echo)
    let source
    if (wave === 'noise') {
      source = ctx.createBufferSource()
      source.buffer = noise
      const filter = ctx.createBiquadFilter()
      filter.type = 'highpass'
      filter.frequency.value = hz
      source.connect(filter).connect(env)
    } else {
      source = ctx.createOscillator()
      source.type = wave
      source.frequency.value = hz
      if (wave === 'sine' && hz===145) source.frequency.exponentialRampToValueAtTime(47,when+.085)
      source.connect(env)
    }
    source.start(when)
    source.stop(when+life)
  }

  function step(i,at) {
    const {bpm,index,key,chords,notes} = track
    const beat = 60/bpm, bar = i>>3, part = i%8, root = chords[bar%8]
    const pitch = degree => 440 * 2**((key + [0,2,4,5,7,9,11][degree%7] + 12*Math.floor(degree/7) - 69)/12)
    if (!part) {
      for (const third of [0,2,4,6]) voice('sine',pitch(root+third),at+third*.012,beat*5,.066,.1)
    }
    if (!part || part===[5,3,6,4,5,3][index])
      voice('sine',pitch(root)/2,at,beat*2.5,.21,.02)
    const note = notes[(part+bar*3)%8]+(bar>=8 ? 2 : 0)
    if (['10100110','11011010','10010100','10110011','10101001','10110110'][index][part]==='1') {
      const hz = pitch(note)
      const decay = beat*[1.8,1,3,1.35,2.1,1.4][index]
      voice(index%2 ? 'triangle':'sine',hz,at,decay,.108,.012,true)
      voice('sine',hz*[2,3,1.005,2,3,2.006][index],at,decay*.65,.026,.005,true)
    }
    if (!part || (part===4 && index!==2) || (index%2 && part===7 && bar%2))
      voice('sine',145,at,.32,.26,.004)
    if (part===2 || part===6) voice('noise',1200,at,.14,index===2 ? .012 : .048)
    if (part%2) voice('noise',6700,at,.07,.027,.002)
  }

  function pump() {
    if (!bus) return
    const interval = 30/track.bpm
    next = Math.max(next,Math.ceil((ctx.currentTime-start-.015)/interval))
    while (start+next*interval<ctx.currentTime+.3) {
      step(next%128,Math.max(ctx.currentTime,start+next*interval))
      next++
    }
  }
  function stop() {
    if (!bus) return
    bus.gain.setTargetAtTime(0,ctx.currentTime,.008)
    bus = null
  }
  function cue(song,seconds) {
    stop()
    track = song
    bus = ctx.createGain()
    bus.connect(master)
    echo = ctx.createDelay()
    echo.delayTime.value = 45/song.bpm
    const wet = ctx.createGain()
    wet.gain.value = .23
    echo.connect(wet).connect(bus)
    start = ctx.currentTime-seconds
    next = Math.ceil(seconds*song.bpm/30)
    pump()
  }
  return {cue,stop,pump,position:()=>mod(ctx.currentTime-start,track.duration),
    resume:()=>ctx.resume(),suspend:()=>ctx.suspend(),close:()=>ctx.close()}
}

const paths = {
  home:'M3 10 12 2l9 8v11h-6v-7H9v7H3z',
  library:'M9 18V6l11-3v12M9 9l11-3M9 18a3.5 3 0 1 1-7 0 3.5 3 0 1 1 7 0M20 15a3.5 3 0 1 1-7 0 3.5 3 0 1 1 7 0',
  settings:'M10 2h4l.6 3 2 .8 2.6-1.5L22 8l-2.4 2 .1 3 2.3 2-2.7 4-2.7-1.3-2 .9L14 22h-4l-.6-3.4-2-.9L4.7 19 2 15l2.3-2 .1-3L2 8l2.8-3.7 2.6 1.5 2-.8zM16 12a4 4 0 1 1-8 0 4 4 0 1 1 8 0',
  draw:'M10 4q1 8 9 9-8 1-9 9-1-8-9-9 8-1 9-9zM19 1v6m-3-3h6',
  play:'M6 4Q6 2 8 3L21 11Q22 12 21 13L8 21Q6 22 6 20Z',
  pause:'M6 4h4v16H6zM14 4h4v16h-4z',
  next:'M4 5l11 7-11 7zM17 5h2v14h-2z',prev:'M20 5 9 12l11 7zM5 5h2v14H5z',
  down:'M6 9l6 6 6-6', right:'M9 6l6 6-6 6', left:'M15 6l-6 6 6 6',
  shuffle:'M3 6h2c6 0 7 12 13 12h3m-3-3 3 3-3 3M3 18h2q2 0 4-3m6-8q1-1 3-1h3m-3-3 3 3-3 3',
  lyrics:'M3 4h18v13H11l-5 4v-4H3zm4 5h10M7 13h6',
  queue:'M3 5h15M3 10h11M3 15h7M19 10v8a3 3 0 1 1-3-3h3m0-5 3 2',
  vinyl:'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M15 12a3 3 0 1 1-6 0 3 3 0 1 1 6 0M5 12q1-5 6-7m2 14q5-1 6-7',
  cd:'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M14 12a2 2 0 1 1-4 0 2 2 0 1 1 4 0M6 12l3-3m6 6 3-3',
  cassette:'M2 5h20v14H2zM5 19l2-4h10l2 4M7 8h10a2 2 0 0 1 0 4H7a2 2 0 0 1 0-4M8 10h.1m7.9 0h.1',
  reel:'M2 9a5 5 0 1 0 10 0 5 5 0 1 0-10 0m10 0a5 5 0 1 0 10 0 5 5 0 1 0-10 0M3 12l4 7h10l4-7M7 9h.1M17 9h.1',
  dazzle:'M4 18 9 5l5 13M6 14h6m4-4q5-2 5 2v6m0-5q-6-1-6 3 1 4 6 1',
  eject:'M4 14l8-10 8 10zM4 18h16',stop:'M6 6h12v12H6z',
}
function icon(name) {
  const filled = ['play','pause','prev','next','stop'].includes(name)
  return `<svg viewBox="0 0 24 24" aria-hidden="true"><path fill="${filled?'currentColor':'none'}" stroke="currentColor" stroke-linecap="round" stroke-linejoin="round" stroke-width="${filled?1:1.8}" d="${paths[name]}"/></svg>`
}
function button(action,label,symbol,content='',extra='') {
  return `<button type="button" data-act="${action}" aria-label="${label}" ${extra}>${symbol?icon(symbol):''}${content}</button>`
}
const art = i => `<img draggable="false" alt="" src="${songs[i].cover}">`
const info = i => `<span class="dd-info"><strong>${songs[i].title}</strong><small>${songs[i].artist}</small></span>`
const playKey = () => button('toggle','Play','play','','data-drag="play"')
const screws = '<i class="dd-bolt"></i>'.repeat(4)
const slider = name => `role="slider" tabindex="0" aria-label="${name}" aria-valuemin="0" aria-valuemax="100" aria-valuenow="0"`

function tape(type) {
  const cassette = type==='cassette'
  return `<div class="dd-machine dd-${type}">${screws}
    <div class="dd-face">
      <div class="dd-print"><b data-title></b><span>${cassette?'A':'STEREO'}</span></div>
      <div class="dd-wheels">${['Supply','Take-up'].map(label=>`
        <div class="dd-wheel" data-drag="reel" ${slider(label+' reel')}>
          <div class="dd-tape"></div>
          <div class="dd-flange"><i></i><i></i><i></i><b></b></div>
        </div>`).join('')}</div>
      <div class="dd-stripes"></div>
      <div class="dd-print"><span data-artist></span><b>${cassette?'C60':'REEL'}</b></div>
    </div>
    ${cassette?'<div class="dd-foot"><i></i><i></i><i></i><i></i></div>':
      '<div class="dd-path"><i></i><i></i></div><div class="dd-meters"><i></i><i></i></div>'}
  </div>`
}

function machines() {
  return `<div class="dd-mech" data-mode="vinyl">
    <div class="dd-turntable">
      ${button('record','Spin record or toggle playback',null,'<span class="dd-grooves"><img alt="" draggable="false"></span>','data-drag="record"')}
      <div class="dd-pivot"></div>
      <div class="dd-arm" ${slider('Tonearm, drag to seek or press to lift')} data-drag="arm">
        <i class="dd-weight"></i><i class="dd-tube"></i><i class="dd-head"></i><i class="dd-bearing"></i>
      </div>
    </div>
  </div>
  <div class="dd-mech" data-mode="cassette">${tape('cassette')}</div>
  <div class="dd-mech" data-mode="reel">${tape('reel')}</div>
  <div class="dd-mech" data-mode="cd">
    <div class="dd-optical">
      <div class="dd-tray">
        ${button('record','Play or pause disc',null,'<img alt="" draggable="false">','class="dd-disc"')}
      </div>
      <div class="dd-keys">${button('prev','Previous track','prev')}${button('toggle','Play','play')}${button('next','Next track','next')}${button('stop','Stop','stop')}${button('eject','Open tray','eject')}</div>
    </div>
  </div>
  <div class="dd-mech" data-mode="dazzle">
    <div class="dd-poster"><img alt="" draggable="false"></div>
    ${button('lyrics','Open lyrics',null,'<span class="dd-word"></span>')}
  </div>`
}

function markup() {
  const nav = ['home','library','draw','settings']
  const deckKeys = Object.entries(decks).map(([id,name])=>button('deck-'+id,name,id,`<span>${name}</span>`)).join('')
  return `<div class="dd-frame">
    <canvas aria-hidden="true" width="585" height="600"></canvas>
    <div class="dd-main">
      <div data-page="home">
        <div class="dd-hero">
          <img alt="" draggable="false">
          <div class="dd-mark">d</div>
          <div class="dd-lead"><h2>Dazz Wazzit!</h2>
            ${button('player','View player',null,'View'+icon('right'))}
            ${button('draw','Draw',null,'Draw')}
            <small></small>
          </div>
        </div>
        <h3>Recents</h3><div class="dd-recents"></div>
        <h3>On the shelf</h3>
        <div class="dd-shelf">${songs.map((s,i)=>button('song-'+i,'Play '+s.title,null,art(i)+info(i))).join('')}</div>
      </div>
      <div data-page="library">
        <h2>6 Tracks</h2>
        <div class="dd-switch">${button('cards','Cards',null,'Cards')}${button('list','List',null,'List')}<small></small></div>
        <div class="dd-stack" data-drag="cards">
          ${songs.map((s,i)=>button('song-'+i,'Play '+s.title+' by '+s.artist,null,art(i)+info(i)+`<span class="dd-length">Demo <small>${time(s.duration)}</small></span>`)).join('')}
        </div>
        <div class="dd-browse">${button('back','Previous card','left')}<span></span>${button('forward','Next card','right')}</div>
        <div class="dd-list">${songs.map((s,i)=>button('song-'+i,'Play '+s.title,null,art(i)+info(i)+`<small>${time(s.duration)}</small>`)).join('')}</div>
      </div>
      <div data-page="draw">
        <h2>Draw</h2>
        <div class="dd-drawbody">
          <div class="dd-fan">${[2,1,0].map(art).join('')}</div>
          <div class="dd-win" aria-live="polite"></div>
          <div class="dd-picks"></div>
          ${button('pull','Draw ten cards','draw','Draw 10')}
        </div>
      </div>
      <div data-page="settings">
        <h2>Settings</h2>
        <h3>Appearance</h3>
        <div class="dd-group">
          ${button('accent','Accent colour','draw','Accent <strong></strong>'+icon('right'))}
          ${button('waves','Waves','reel','Waves <i></i>','role="switch"')}
          ${button('speed','Motion speed','next','Motion <strong></strong>'+icon('right'))}
        </div>
        <h3>Player</h3><div class="dd-group">${deckKeys}</div>
      </div>
      <nav aria-label="Demo navigation">${nav.map(n=>button(n,n[0].toUpperCase()+n.slice(1),n)).join('')}</nav>
    </div>
    <div class="dd-sheet">
      <div class="dd-base"></div>
      <div class="dd-mini">
        ${button('player','Expand player',null,'<img alt="" draggable="false">','data-drag="sheet"')}
        ${button('shuffle','Shuffle track','shuffle')}
      </div>
      <div class="dd-full">
        <div class="dd-stage">${machines()}</div>
        <div class="dd-top" data-drag="sheet">
          ${button('collapse','Minimize player','down')}<i></i><span>Demo</span>
        </div>
        <div class="dd-lines" aria-label="Lyrics"></div>
        <div class="dd-tabs">${deckKeys}${button('lyrics','Lyrics','lyrics','<span>Lyrics</span>')}</div>
        <div class="dd-seek" data-drag="seek" ${slider('Track position')}>
          <div class="dd-waveform"></div><div class="dd-needle"></div>
          <small></small><small></small>
        </div>
        <div class="dd-controls">
          ${button('collapse','Minimize player','down')}${button('home','Home','home')}${button('prev','Previous track','prev')}${button('next','Next track','next')}${button('library','Library','queue')}
        </div>
      </div>
      ${button('player','Now playing',null,'<strong data-title></strong><small data-artist></small>','class="dd-meta" data-drag="sheet"')}
      <div class="dd-transport">${playKey()}</div>
    </div>
  </div>`
}

export function mountDazzDemo(element,{screen='player',deck='vinyl',compact=false}={}) {
  const css = new URL('demo.css',import.meta.url).href
  if (!Array.from(document.styleSheets).some(s=>s.href===css) && !document.querySelector(`link[href="${css}"]`)) {
    const link = document.createElement('link')
    link.rel = 'stylesheet'
    link.href = css
    document.head.append(link)
  }
  const root = document.createElement('div')
  root.className='dazz-demo dd-host'
  root.setAttribute('role','region')
  root.setAttribute('aria-label','Dazz It! interactive demo')
  root.innerHTML = markup()
  element.append(root)
  const $ = sel=>root.querySelector(sel)
  const all = sel=>Array.from(root.querySelectorAll(sel))
  const key = id=>$(`[data-act="${id}"]`)
  const frame=$('.dd-frame'), sheet=$('.dd-sheet'), meta=$('.dd-meta'), transport=$('.dd-transport')
  const mini=$('.dd-mini'), main=$('.dd-main'), stage=$('.dd-stage'), lines=$('.dd-lines')
  const canvas=$('canvas'), ctx=canvas.getContext('2d')
  const seekBar=$('.dd-seek'), pointer=$('.dd-needle'), word=$('.dd-word')
  const record=$('.dd-grooves'), arm=$('.dd-arm'), disc=$('.dd-disc'), tray=$('.dd-tray')
  const machines=all('.dd-mech'), cards=all('.dd-stack button')
  const packs=all('.dd-tape'), flanges=all('.dd-flange'), meters=all('.dd-meters i')
  const sliders=all('[role="slider"]')
  const signal = new AbortController()
  const listen = (el,type,fn,options={})=>el.addEventListener(type,fn,{...options,signal:signal.signal})
  const reduced = matchMedia('(prefers-reduced-motion: reduce)')
  const emit = (name,detail)=>element.dispatchEvent(new CustomEvent('dazz:'+name,{bubbles:true,detail}))
  const state = ()=>emit('state',{playing,screen,deck})
  if (!pages.includes(screen)) screen='player'
  if (!Object.hasOwn(decks,deck)) deck='vinyl'
  let base=full(screen)?'home':screen, song=songs[0], recent=[0,1,2,3,4,5]
  let height=844, scale=1, active=false, visible=false, destroyed=false
  let playing=false, audio, position=0, speed=1, accentIndex=0, waves=true, list=false
  let spin=0, motor=0, free=0, spool=[0,0], phase=0, lastWave=-1, lastFrame=0, raf=0
  let drag=null, lastWord=-1, lastLine=-1, followAt=0, autoScroll=false, scrollTarget=0
  let traySwap=false, drawCards=[], clock=0, bars=[], currentBar=-1, second=-1
  let lineButtons=[], lineWords=[], cardIndex=-1, suppress=false
  const accents=[['Artwork'],['Aqua','#69d6df'],['Honey','#ffbf68'],['Rose','#ff91a6']]
  const accent=()=>accents[accentIndex][1]||song.accent
  const fraction=()=>position/song.duration
  const springs=[]
  function spring(value,frequency=19,damping=.88) {
    const s={x:value,target:value,v:0,frequency,damping,held:false,
      snap(x){this.target=this.x=x;this.v=0}}
    springs.push(s)
    return s
  }
  const panel=spring(+full(screen)), pile=spring(0,17,.8), pickup=spring(0,15)
  const wobble=spring(0,21,.78), slide=spring(0,16), pop=spring(1,23,.78), flick=spring(0)
  const fades=machines.map(m=>spring(+(m.dataset.mode===deck),20))
  function advance(s,dt) {
    if (s.held || (s.x===s.target && !s.v)) return
    if (reduced.matches) return s.snap(s.target)
    const w=s.frequency
    for(let remaining=dt;remaining>0;remaining-=.008) {
      const h=Math.min(.008,remaining)
      s.v+=((s.target-s.x)*w*w-2*s.damping*w*s.v)*h
      s.x+=s.v*h
    }
    if (Math.abs(s.target-s.x)<.0004 && Math.abs(s.v)<.004) s.snap(s.target)
  }
  function resize() {
    if (!root.clientWidth || !root.clientHeight) return
    height=clamp(390*root.clientHeight/root.clientWidth,compact?708:740,918)
    scale=Math.min(root.clientWidth/390,root.clientHeight/height)
    frame.style.height=height+'px'
    frame.style.transform=`translate(-50%,-50%) scale(${scale})`
    root.classList.toggle('dd-short',height<790)
    moveSheet()
    if (screen==='lyrics') centerLyrics(true)
  }
  // One continuous translation from the mini player's top edge to the full sheet.
  // Metadata and the play key stay mounted and follow their own local offsets.
  function moveSheet() {
    const p=panel.x, opacity=clamp(p)
    sheet.style.transform=`translateY(${(height-150)*(1-p)}px)`
    $('.dd-base').style.opacity=opacity
    $('.dd-full').style.opacity=clamp(p*2)
    mini.style.opacity=clamp(1-p*2)
    meta.style.transform=`translate(${-10*p}px,${(height-330)*p}px) scale(${.68+.32*opacity})`
    transport.style.transform=`translate(${-6*p+flick.x}px,${(height-86)*p}px) scale(${.74+.26*opacity})`
    main.style.opacity=clamp(1-p*1.6)
    main.style.transform=`scale(${1-.06*opacity})`
  }
  function setScreen(name,initial=false) {
    if (!pages.includes(name) || destroyed) return
    screen=name
    if (!full(name)) base=name
    panel.target=+full(name)
    main.inert=mini.inert=full(name)
    $('.dd-full').inert=!full(name)
    all('[data-page]').forEach(p=>p.hidden=p.dataset.page!==base)
    all('nav button').forEach(b=>b.setAttribute('aria-pressed',b.dataset.act===base))
    root.classList.toggle('dd-reading',name==='lyrics')
    root.classList.toggle('dd-expanded',full(name))
    lines.inert=name!=='lyrics'
    stage.inert=name==='lyrics'
    meta.setAttribute('aria-label',(full(name)?'Minimize ':'Expand ')+song.title)
    if (name==='lyrics') {followAt=0; centerLyrics(true)}
    if (initial || reduced.matches) {panel.snap(panel.target);moveSheet()}
    state()
    wake()
  }
  function setDeck(name) {
    if (!Object.hasOwn(decks,name) || destroyed) return
    deck=name
    machines.forEach((m,i)=>{
      m.inert=m.dataset.mode!==name
      fades[i].target=+!m.inert
    })
    all('[data-act^="deck-"]').forEach(b=>b.setAttribute('aria-pressed',b.dataset.act==='deck-'+name))
    key('lyrics').setAttribute('aria-pressed',screen==='lyrics')
    state()
    wake()
  }
  function updateTransport() {
    all('[data-act="toggle"]').forEach(b=>{
      b.innerHTML=icon(playing?'pause':'play')
      b.setAttribute('aria-label',playing?'Pause':'Play')
      b.setAttribute('aria-keyshortcuts','ArrowLeft ArrowRight')
    })
    root.classList.toggle('dd-running',playing)
    state()
    wake()
  }
  function pressAllowed() {
    return audio || !navigator.userActivation || navigator.userActivation.hasBeenActive
  }
  function play() {
    if (destroyed || playing || !pressAllowed()) return
    audio ??= instrument()
    if (active) audio.resume()
    else audio.suspend()
    if (!traySwap) slide.target=0
    playing=true
    audio.cue(song,position)
    updateTransport()
  }
  function pause() {
    if (destroyed || !playing) return
    position=audio.position()
    audio.stop()
    playing=false
    updateTransport()
  }
  function seek(x,commit=true) {
    position=clamp(x,0,.99999)*song.duration
    if (playing && commit) audio.cue(song,position)
    sync()
    wake()
  }
  function theme() {
    root.style.setProperty('--dd-a',accent())
    root.style.setProperty('--dd-b',song.accent2)
    key('accent').querySelector('strong').textContent=accents[accentIndex][0]
    key('waves').setAttribute('aria-checked',waves)
    key('speed').querySelector('strong').textContent=speed===1?'Normal':speed>1?'Fast':'Slow'
    canvas.hidden=!waves
    lastWave=-1
    wake()
  }
  function loadSong(index,initial=false) {
    const {title,artist,cover,accent,accent2}=song=songs[index]
    recent=[index,...recent.filter(i=>i!==index)]
    position=0
    lastLine=lastWord=currentBar=second=-1
    all('[data-title]').forEach(el=>el.textContent=title)
    all('[data-artist]').forEach(el=>el.textContent=artist)
    meta.setAttribute('aria-label',(full(screen)?'Minimize ':'Expand ')+title)
    all('.dd-hero img,.dd-mini img,.dd-poster img,.dd-grooves img').forEach(img=>img.src=cover)
    $('.dd-lead small').textContent=(index+1)+' of 6'
    $('.dd-recents').innerHTML=recent.map(i=>button('song-'+i,'Play '+songs[i].title,null,art(i)+info(i)+icon('play'))).join('')
    if (!initial && deck==='cd' && full(screen) && !reduced.matches) {
      traySwap=true
      slide.target=1
    } else {
      traySwap=false
      slide.snap(0)
      disc.firstChild.src=cover
    }
    lines.innerHTML=Array.from({length:16},(_,i)=>{
      const line=song.lines[i%8]
      return button('line-'+i,'Seek to '+line,null,line.split(' ').map(w=>'<span>'+w+'</span>').join(' '))
    }).join('')
    lineButtons=all('.dd-lines button')
    lineWords=lineButtons.map(b=>Array.from(b.children))
    $('.dd-waveform').innerHTML='<i></i>'.repeat(65)
    bars=all('.dd-waveform i')
    bars.forEach((b,i)=>b.style.height=(6+26*Math.abs(Math.cos(i*.21+index)*Math.sin(2+i*.66+index*.7)) + 7*Math.sin(i*1.27)**2)+'px')
    $('.dd-seek small:last-child').textContent=time(song.duration)
    theme()
    sync()
    if (screen==='lyrics') centerLyrics(true)
    emit('track',{index,title,artist,cover,accent,accent2})
  }
  function playTrack(i) {
    if (!Number.isInteger(i) || !songs[i] || destroyed) return
    const changed=song.index!==i
    if (changed) loadSong(i)
    else position=0
    if (playing) audio.cue(song,position)
    else play()
    sync()
  }

  function centerLyrics(immediate=false) {
    const current=lineButtons[lastLine]
    if (!current || screen!=='lyrics' || followAt>clock) return
    scrollTarget=current.offsetTop+(current.offsetHeight-lines.clientHeight)/2
    autoScroll=!(immediate||reduced.matches)
    if (!autoScroll) lines.scrollTop=scrollTarget
  }
  function sync() {
    const p=fraction(), line=Math.floor(p*16), words=lineWords[line]
    const n=Math.floor((p*16-line)*words.length)
    if (line!==lastLine || n!==lastWord) {
      if (line!==lastLine) {
        lineButtons[lastLine]?.removeAttribute('aria-current')
        lineButtons[line].setAttribute('aria-current','true')
        lastLine=line
        centerLyrics()
      }
      lastWord=n
      words.forEach((w,i)=>w.className=i===n?'dd-now':i<n?'dd-sung':'')
      word.textContent=words[n].textContent
      word.style.fontSize=Math.min(94,610/word.textContent.length)+'px'
      pop.snap(.68)
      pop.target=1
    }
    const index=Math.floor(p*bars.length)
    if (currentBar!==index) {
      bars.forEach((b,i)=>b.classList.toggle('dd-played',i<=index))
      currentBar=index
    }
    if (second!==Math.floor(position)) {
      second=Math.floor(position)
      $('.dd-seek small').textContent=time(position)
    }
    for (const el of sliders) {
      const val=String(Math.round(p*100))
      if (el.getAttribute('aria-valuenow')!==val) {
        el.setAttribute('aria-valuenow',val)
        el.setAttribute('aria-valuetext',time(position))
      }
    }
    pointer.style.transform='translateX('+p*342+'px)'
    if (!pickup.held) pickup.target=playing ? 1+p : 0
  }

  function drawWaves() {
    const ink=accent(), energy=playing ? 1.24+.16*Math.sin(fraction()*128*Math.PI):.44
    ctx.clearRect(0,0,585,600)
    for (let j=0;j<3;j++) {
      const t=phase*(.45-j*.05), offset=j*.86
      const crest=(x)=>300+j*27+energy*(Math.sin(x*.007-t+offset)*64+Math.sin(x*.012-t*.62+j*1.5)*23)
      for (let k=0;k<13;k++) {
        const width=k/13
        ctx.beginPath()
        for(let x=0;x<=600;x+=12) {
          const twist=Math.sin(x*.006-t*.58+2*j+.4)
          ctx.lineTo(x,crest(x)+width*twist*112)
        }
        ctx.lineWidth=k?9:1.45
        ctx.strokeStyle=ink
        ctx.globalAlpha=(k?.044*(1-width)**2:.42)*(1-j*.22)
        ctx.stroke()
      }
    }
    ctx.fillStyle='#fff'
    for (let i=0;i<32;i++) {
      ctx.globalAlpha=.12+.12*Math.cos(phase*.5+i)
      ctx.beginPath()
      ctx.arc((i*213.3+phase*3)%585,mod(i*72.83-phase*(4+i%3),600),.7+i%3*.63,0,Math.PI*2)
      ctx.fill()
    }
    ctx.globalAlpha=1
  }
  function moveCards() {
    const front=clamp(Math.round(pile.x),0,5)
    if (front!==cardIndex) {
      cardIndex=front
      $('.dd-switch small').textContent=(6-front)+' left'
      $('.dd-browse span').textContent=(front+1)+' of 6'
      key('back').disabled=front===0
      key('forward').disabled=front===5
      cards.forEach((c,i)=>c.inert=i!==front)
    }
    cards.forEach((c,i)=>{
      const d=i-pile.x, back=Math.max(0,d), gone=Math.max(0,-d)
      c.style.transform=`translate(${back*6-gone*303}px,${back*4+gone*19}px) rotate(${back*2.6-gone*13}deg) scale(${1-back*.021})`
      c.style.opacity=clamp(2-gone)
    })
  }
  function pull() {
    const picks=Array.from({length:10},()=>Math.floor(Math.random()*6))
    const best=Math.floor(Math.random()*10)
    $('.dd-fan').hidden=true
    $('.dd-win').innerHTML=art(picks[best])+info(picks[best])
    $('.dd-picks').innerHTML=picks.map((n,i)=>button('song-'+n,'Play '+songs[n].title,null,art(n),i===best?'class="dd-rare"':'')).join('')
    drawCards=all('.dd-picks button').map((el,i)=>({el,delay:i*.045,x:0,v:0,target:1,frequency:19,damping:.78,snap(x){this.target=this.x=x;this.v=0}}))
    key('pull').innerHTML=icon('draw')+'Draw again'
    key('pull').setAttribute('aria-label','Draw ten cards again')
    wake()
  }
  function mechanics(dt) {
    const p=fraction()
    if (traySwap && slide.x>.96) {
      disc.firstChild.src=song.cover
      slide.target=0
      traySwap=false
    }
    const stopped=reduced.matches || !playing
    motor+=((stopped?0:1)-motor)*(1-Math.exp(-dt*(playing?2.6:1.9)))
    if (motor<.001) motor=0
    if (!reduced.matches && drag?.kind!=='recordFree') {
      spin=mod(spin+(motor*(deck==='cd'?248:200)+free)*dt,360)
      free*=Math.exp(-dt*2.2)
      if (Math.abs(free)<.1) free=0
    }
    const angle=pickup.x<1 ? -8.48-pickup.x*10.06 : -18.54-(pickup.x-1)*24.79
    arm.style.transform='rotate('+angle+'deg)'
    record.style.transform='rotate('+(spin+wobble.x)+'deg)'
    disc.style.transform='rotate('+(slide.x>.1?0:spin)+'deg)'
    tray.style.transform='translateY('+slide.x*94+'px)'
    word.style.transform='scale('+pop.x+')'
    for(let i=0;i<2;i++){
      const r=Math.sqrt(.105+.895*(i?p:1-p))
      if (!reduced.matches) spool[i]=mod(spool[i]+motor*106*dt/r,360)
      for(const j of [i,i+2]) {
        packs[j].style.transform='scale('+r+')'
        flanges[j].style.transform='rotate('+spool[i]+'deg)'
      }
      meters[i].style.transform='rotate('+(!stopped?Math.sin(phase*4+i)*15+Math.cos(phase*7)*9:-29)+'deg)'
    }
  }
  function tick(now) {
    raf=0
    if (!active) return
    const dt=lastFrame?clamp((now-lastFrame)/1000,0,.05):1/60
    lastFrame=now
    clock+=dt
    if (playing && !drag?.seeking) {
      position=audio.position()
      audio.pump()
    }
    sync()
    for(const s of springs) advance(s,dt*speed)
    moveSheet()
    machines.forEach((m,i)=>{
      const f=fades[i].x
      m.style.opacity=clamp(f)
      m.style.transform='scale('+(.92+.08*f)+') translateY('+(1-f)*16+'px)'
      m.style.visibility=f<=0?'hidden':'visible'
    })
    if (full(screen) || panel.x>.01 || traySwap) mechanics(dt)
    if (base==='library' && !list) moveCards()
    if (screen==='draw') {
      for(const c of drawCards) {
        c.delay-=dt*speed
        if (c.delay<0 || reduced.matches) advance(c,dt*speed)
        c.el.style.transform=`translateY(${(1-c.x)*85}px) perspective(300px) rotateY(${(1-c.x)*90}deg) scale(${.6+.4*c.x})`
        c.el.style.opacity=clamp(c.x)
      }
    }
    if (screen==='lyrics') {
      if (followAt && clock>followAt) {followAt=0;centerLyrics()}
      if (autoScroll) {
        const delta=scrollTarget-lines.scrollTop
        if (Math.abs(delta)<1.5) {lines.scrollTop=scrollTarget;autoScroll=false}
        else lines.scrollTop+=Math.sign(delta)*Math.max(1,Math.abs(delta)*(1-Math.exp(-13*dt*speed)))
      }
    }
    const flowing=waves && !reduced.matches
    if (!reduced.matches) phase+=dt*speed*(playing?2.25:.44)
    if (waves && (lastWave<0 || flowing && now-lastWave>=(playing?30:65))) {
      drawWaves()
      lastWave=now
    }
    if (playing || flowing || (screen==='lyrics' && (autoScroll || followAt)) ||
        (screen==='draw' && drawCards.some(c=>c.x!==1)) ||
        (full(screen) && !reduced.matches && (free || motor)) || springs.some(s=>s.x!==s.target || s.v)) wake()
  }
  function wake() {
    if (active && !raf) raf=requestAnimationFrame(tick)
  }
  function visibility() {
    active=visible && !document.hidden && !destroyed
    if (active) {
      if (playing) audio.resume()
      lastFrame=0
      wake()
    } else {
      cancelAnimationFrame(raf)
      raf=0
      audio?.suspend()
    }
  }

  function browse(n) {
    pile.target=clamp(n,0,5)
    wake()
  }
  function next(dir) {playTrack(mod(song.index+dir,6))}
  function toggle(){playing?pause():play()}
  function activate(action) {
    const [type,id]=action.split('-')
    switch(type) {
      case 'player': setScreen(full(screen)?base:'player');break
      case 'collapse': setScreen(base);break
      case 'lyrics': setScreen(screen==='lyrics'?'player':'lyrics');break
      case 'deck':
        if (screen==='lyrics') setScreen('player')
        setDeck(id)
        break
      case 'prev': next(-1);break
      case 'next': next(1);break
      case 'shuffle': next(1+Math.floor(Math.random()*5));break
      case 'toggle': case 'record': toggle();break
      case 'stop': pause();seek(0);break
      case 'eject':
        if (traySwap) disc.firstChild.src=song.cover
        traySwap=false
        pause()
        slide.target=1-slide.target
        key('eject').setAttribute('aria-label',slide.target?'Close tray':'Open tray')
        wake()
        break
      case 'song': playTrack(+id);setScreen('player');break
      case 'line': followAt=0;seek(+id/16);play();centerLyrics();break
      case 'back': case 'forward': browse(pile.target+(type==='back'?-1:1));break
      case 'cards': case 'list':
        list=type==='list'
        $('.dd-stack').hidden=$('.dd-browse').hidden=list
        $('.dd-list').hidden=!list
        key('cards').setAttribute('aria-pressed',!list)
        key('list').setAttribute('aria-pressed',list)
        wake()
        break
      case 'waves': waves=!waves;theme();break
      case 'speed': speed=speed===1?1.45:speed>1?.68:1;theme();break
      case 'accent': accentIndex=(accentIndex+1)%accents.length;theme();break
      case 'pull': pull();break
      default: setScreen(type)
    }
  }
  listen(root,'click',e=>{
    if (suppress && e.detail) {suppress=false;return}
    const b=e.target.closest('button')
    if (b) activate(b.dataset.act)
    else if (e.target.closest('.dd-arm')) toggle()
    else if (e.target.closest('.dd-wheel')) seek(fraction()+.05)
  })
  listen(root,'keydown',e=>{
    const el=e.target, dir=['ArrowRight','ArrowUp'].includes(e.key)?1:['ArrowLeft','ArrowDown'].includes(e.key)?-1:0
    if (el.matches('[role="slider"]')) {
      if (dir) seek(fraction()+dir*.05)
      else if (e.key==='Home' || e.key==='End') seek(+(e.key==='End'))
      else if (e.key===' ' || e.key==='Enter') toggle()
      else return
    } else if (e.key==='Escape' && full(screen)) setScreen(screen==='lyrics'?'player':base)
    else if (dir && el.dataset.act==='toggle') next(dir)
    else if (dir && el.closest('.dd-stack')) {
      browse(pile.target+dir)
      cards[pile.target].inert=false
      cards[pile.target].focus({preventScroll:true})
    } else return
    e.preventDefault()
  })
  const holdLyrics=()=>{followAt=clock+3.2;autoScroll=false;wake()}
  for (const event of ['touchstart','touchmove','wheel','pointerdown','keydown']) listen(lines,event,holdLyrics,{passive:true})

  // Leave vertical scrolling to the page outside the expansion handle. Touch
  // pointers only acquire capture after crossing the direction threshold.
  const resist=(value,limit)=>{
    const bound=clamp(value,0,limit), d=value-bound
    return bound+.55*d/(1+.55*Math.abs(d))
  }
  const rotary=(e,d)=>Math.atan2(e.clientY-d.cy,e.clientX-d.cx)
  function begin(e) {
    if (drag || e.button!==0 || !e.isPrimary) return
    suppress=false
    const el=e.target.closest('[data-drag]')
    if (!el) return
    const kind=el.dataset.drag
    const box=(kind==='arm'?$('.dd-pivot'):el).getBoundingClientRect()
    const d=drag={kind,el,id:e.pointerId,x:e.clientX,y:e.clientY,box,progress:fraction(),
      cx:box.left+box.width/2,cy:box.top+box.height/2,start:0,dx:0,dy:0,vx:0,vy:0,
      turn:0,t:e.timeStamp,locked:false,spin,arm:pickup.x}
    d.angle=rotary(e,d)
    if (kind==='sheet' || kind==='cards') {
      d.spring=kind==='sheet'?panel:pile
      d.start=d.spring.x
      d.spring.held=true
    }
    if (el.hasPointerCapture(e.pointerId)) el.releasePointerCapture(e.pointerId)
  }
  function move(e) {
    const d=drag
    if (!d || d.id!==e.pointerId) return
    const dx=(e.clientX-d.x)/scale, dy=(e.clientY-d.y)/scale
    if (!d.locked) {
      if (Math.hypot(dx,dy)<7) return
      if (d.kind==='sheet' ? Math.abs(dx)>Math.abs(dy) :
          ['cards','play','seek'].includes(d.kind) && Math.abs(dy)>Math.abs(dx)) return end(e,true)
      d.locked=true
      d.el.setPointerCapture(e.pointerId)
      if (d.kind==='record' && !playing) {d.kind='recordFree';free=0}
      if (d.kind==='arm') pickup.held=true
      d.seeking=['arm','reel','seek'].includes(d.kind)
      if (d.seeking && playing) audio.stop()
    }
    const f=1000/Math.max(5,e.timeStamp-d.t)
    d.vx=.55*d.vx+.45*(dx-d.dx)*f
    d.vy=.55*d.vy+.45*(dy-d.dy)*f
    d.dx=dx; d.dy=dy; d.t=e.timeStamp
    const a=rotary(e,d), delta=mod(a-d.angle+Math.PI,2*Math.PI)-Math.PI
    d.angle=a
    d.turn+=delta*180/Math.PI
    switch(d.kind) {
      case 'sheet': panel.x=resist(d.start-dy/(height-150),1);moveSheet();break
      case 'play': flick.snap(clamp(dx*.4,-44,44));break
      case 'cards': pile.x=resist(d.start-dx/303,5);moveCards();break
      case 'recordFree': spin=d.spin+d.turn;free=clamp(delta*57.3*f,-1600,1600);break
      case 'record': wobble.snap(4*Math.tanh(d.turn/45));break
      case 'seek': seek((e.clientX-d.box.left)/d.box.width,false);break
      case 'reel':
        seek(d.progress+d.turn/540,false)
        spool=spool.map(v=>v+delta*57.3)
        break
      case 'arm': {
        const start=d.arm<1?d.arm*10.06:10.06+(d.arm-1)*24.79
        const angle=clamp(start-d.turn,0,34.85)
        pickup.x=angle<10.06?angle/10.06:1+(angle-10.06)/24.79
        if (pickup.x>=1) seek(pickup.x-1,false)
        break
      }
    }
    wake()
  }
  function end(e,cancel=false) {
    const d=drag
    if (!d || d.id!==e.pointerId) return
    drag=null
    if (d.spring) d.spring.held=false
    if (!d.locked) {
      if (!cancel && d.kind==='seek') seek((e.clientX-d.box.left)/d.box.width)
      wake()
      return
    }
    suppress=true
    const fresh=e.timeStamp-d.t<90 && !cancel
    if (d.kind==='sheet') {
      panel.v=fresh?clamp(-d.vy/(height-150),-5,5):0
      const expand=cancel?full(screen):panel.x+.499*panel.v>.5
      setScreen(expand?(screen==='lyrics'?'lyrics':'player'):base)
    } else if (d.kind==='cards') {
      pile.v=fresh?clamp(-d.vx/303,-6,6):0
      browse(cancel?pile.target:Math.round(pile.x+.499*pile.v))
    } else if (d.kind==='play') {
      flick.target=0
      if (!cancel && Math.abs(d.dx)>27) next(Math.sign(d.dx))
    } else if (d.kind==='record') wobble.target=0
    else if (d.kind==='recordFree' && !fresh) free=0
    if (d.seeking) {
      pickup.held=false
      if (cancel) seek(d.progress,false)
      if (!cancel && d.kind==='arm' && pickup.x<.5) {
        const held=position
        pause()
        position=held
      } else if (playing) audio.cue(song,position)
      else if (!cancel && d.kind==='arm') play()
      sync()
    }
    wake()
  }
  listen(root,'pointerdown',begin)
  listen(window,'pointermove',move)
  listen(window,'pointerup',e=>end(e))
  listen(window,'pointercancel',e=>end(e,true))
  listen(document,'visibilitychange',visibility)
  listen(reduced,'change',()=>{free=0;motor=0;lastWave=-1;wake()})
  const resizeObserver=new ResizeObserver(resize)
  const observer=new IntersectionObserver(([entry])=>{visible=entry.isIntersecting;visibility()})
  resizeObserver.observe(root)
  observer.observe(root)
  activate('cards')
  loadSong(0,true)
  resize()
  setScreen(screen,true)
  setDeck(deck)
  function destroy() {
    destroyed=true
    signal.abort()
    cancelAnimationFrame(raf)
    observer.disconnect()
    resizeObserver.disconnect()
    audio?.close()
    root.remove()
  }
  return {setScreen,setDeck,playTrack,play,pause,destroy}
}

const standalone=document.querySelector('[data-dazz-standalone]')
if (standalone) mountDazzDemo(standalone,Object.fromEntries(new URLSearchParams(location.search)))
