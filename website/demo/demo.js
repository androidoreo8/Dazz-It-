import {decks,tapePath} from './decks.js'
import {markup,actions,sections,rail,menu,symbols} from './interface.js'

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
  index,title,artist,album:['Tide Tables','Petal Press','Meridian','Postcards','After Rain','Platform Six'][index],cover:new URL('./covers/'+file+'.svg',import.meta.url).href,
  accent,accent2,bpm,key,chords,notes,lines:words.split('|'),duration:3840/bpm
}))

const clamp = (x,min=0,max=1) => Math.min(max,Math.max(min,x))
const mod = (x,n) => (x%n+n)%n
const time = seconds => String(Math.floor(seconds/60)).padStart(2,'0')+':'+String(Math.floor(seconds%60)).padStart(2,'0')

const pages = ['home','library','settings','draw','player','lyrics']
const full = name => name === 'player' || name === 'lyrics'

// Six original 16-bar pieces. Schedule against the audio clock, including across
// loop boundaries. Retire the entire previous voice group when scrubbing.
function instrument() {
  const ctx = new AudioContext()
  const master = ctx.createGain()
  master.gain.value = .32
  const low=ctx.createBiquadFilter(),high=ctx.createBiquadFilter()
  low.type='lowshelf'
  low.frequency.value=180
  high.type='highshelf'
  high.frequency.value=3500
  master.connect(low).connect(high).connect(ctx.destination)
  function mix(volume,bass,treble) {
    master.gain.setTargetAtTime(volume*.0043,ctx.currentTime,.01)
    low.gain.setTargetAtTime(bass,ctx.currentTime,.01)
    high.gain.setTargetAtTime(treble,ctx.currentTime,.01)
  }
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
  return {mix,cue,stop,pump,position:()=>mod(ctx.currentTime-start,track.duration),
    resume:()=>ctx.resume(),suspend:()=>ctx.suspend(),close:()=>ctx.close()}
}

const paths = {
  player:'M8 2h8q6 0 6 6v8q0 6-6 6H8q-6 0-6-6V8q0-6 6-6zM10 7l7 5-7 5z',
  now:'M22 12a10 10 0 1 1-20 0 10 10 0 0 1 20 0M10 7l7 5-7 5z',
  note:'M12 17a4 4 0 1 1-8 0 4 4 0 0 1 8 0V3h6v3h-6',
  album:'M22 12a10 10 0 1 1-20 0 10 10 0 0 1 20 0M16 12a4 4 0 1 1-8 0 4 4 0 1 1 8 0M12 12h.1',
  categories:'M12 2l5 8H7zM3 14h7v7H3zM21 17.5a3.5 3.5 0 1 1-7 0 3.5 3.5 0 1 1 7 0',
  collection:'M2 7v15h15M6 2h16v16H6zM14 13a2 2 0 1 1-4 0 2 2 0 1 1 4 0V6h3',
  arrow:'M4 12h16m-7-7 7 7-7 7', collapse:'M6 9l6 6 6-6', return:'M20 12H4l7 7m-7-7 7-7',
  up:'M6 15l6-6 6 6', select:'M4 13l5 5L20 6', close:'M5 5l14 14M5 19 19 5',
  search:'M17 10a7 7 0 1 1-14 0 7 7 0 1 1 14 0m-2 5 6 6',
  more:'M4 11h1v1H4zM12 11h1v1h-1zM20 11h1v1h-1z',
  expand:'M4 9V4h5m6 0h5v5m0 6v5h-5m-6 0H4v-5',
  like:'M12 21 3 12C-2 4 7 0 12 6 17 0 26 4 21 12Z',
  playlist:'M3 6h12M3 10h12M3 14h7m7-2v8m-4-4h8',
  eq:'M3 5h10m4 0h4M3 12h4m4 0h10M3 19h10m4 0h4M15 2v6M9 9v6m6 1v6',
  output:'M7 2h12v19H7zM3 6v12m14-4a4 4 0 1 1-8 0 4 4 0 1 1 8 0m-4-9v1',
  pipeline:'M5 5h14v14H5zM9 9h6v6H9zM9 2v3m6-3v3M9 19v3m6-3v3M2 9h3m-3 6h3M19 9h3m-3 6h3',
  info:'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0M12 11v6m0-10v.5',
  quiet:'M4 10h3l5-4v12l-5-4H4z',loud:'M4 10h3l5-4v12l-5-4H4zM15 9q3 3 0 6m3-9q6 6 0 12',
  genres:'M3 3h18v7H3zM3 14h7v7H3zM14 14h7v7h-7z',
  person:'M16 7a4 4 0 1 1-8 0 4 4 0 1 1 8 0M3 21q0-10 9-8 9-2 9 8z',
  headphones:'M3 15V11a9 9 0 1 1 18 0v4M3 13h4v8H3zM21 13h-4v8h4z',
  home:'M3 10 12 2l9 8v11h-6v-7H9v7H3z',
  library:'M9 18V6l11-3v12M9 9l11-3M9 18a3.5 3 0 1 1-7 0 3.5 3 0 1 1 7 0M20 15a3.5 3 0 1 1-7 0 3.5 3 0 1 1 7 0',
  settings:'M10 2h4l.6 3 2 .8 2.6-1.5L22 8l-2.4 2 .1 3 2.3 2-2.7 4-2.7-1.3-2 .9L14 22h-4l-.6-3.4-2-.9L4.7 19 2 15l2.3-2 .1-3L2 8l2.8-3.7 2.6 1.5 2-.8zM16 12a4 4 0 1 1-8 0 4 4 0 1 1 8 0',
  draw:'M10 4q1 8 9 9-8 1-9 9-1-8-9-9 8-1 9-9zM19 1v6m-3-3h6',
  play:'M6 4Q6 2 8 3L21 11Q22 12 21 13L8 21Q6 22 6 20Z',
  pause:'M6 4h4v16H6zM14 4h4v16h-4z',
  next:'M4 5l11 7-11 7zM17 5h2v14h-2z',prev:'M20 5 9 12l11 7zM5 5h2v14H5z',
  rewind:'M12 5 2 12l10 7zM22 5l-10 7 10 7z',forward:'M2 5l10 7-10 7zM12 5l10 7-10 7z',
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
  const filled = ['play','pause','prev','next','rewind','forward','stop'].includes(name)
  return `<svg viewBox="0 0 24 24" aria-hidden="true"><path fill="${filled?'currentColor':'none'}" stroke="currentColor" stroke-linecap="round" stroke-linejoin="round" stroke-width="${filled?1:1.8}" d="${paths[name==='studio'?'settings':name]}"/></svg>`
}
function button(action,label,symbol,content='',extra='') {
  return `<button type="button" data-act="${action}" aria-label="${label}" ${extra}>${symbol?icon(symbol):''}${content}</button>`
}
const art = i => `<img draggable="false" alt="" src="${songs[i].cover}">`
const info = i => `<span class="dd-info"><strong>${songs[i].title}</strong><small>${songs[i].artist}</small></span>`
const playKey = () => button('toggle','Play','play','','data-drag="play"')
const slider = name => `role="slider" tabindex="0" aria-label="${name}" aria-valuemin="0" aria-valuemax="100" aria-valuenow="0"`


export function mountDazzDemo(element,{screen='player',deck='vinyl',compact=false,track=0,device='phone'}={}) {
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
  // Keep the local cover placeholder visible while a slow or unavailable image loads.
  root.addEventListener('error',event=>{
    const img=event.target
    if (img instanceof HTMLImageElement) img.removeAttribute('src')
  },true)
  root.innerHTML = markup({button,slider,art,info,icon,playKey,songs,time})
  element.append(root)
  const $ = sel=>root.querySelector(sel)
  const all = sel=>Array.from(root.querySelectorAll(sel))
  const key = id=>$(`[data-act="${id}"]`)
  const frame=$('.dd-frame'), sheet=$('.dd-sheet'), transport=$('.dd-transport')
  const main=$('.dd-main'), stage=$('.dd-stage'), lines=$('.dd-lines')
  const canvas=$('canvas'), ctx=canvas.getContext('2d')
  const strips=all('.dd-waveform span'), tapeLines=all('.dd-reels path')
  const records=all('.dd-grooves'), arms=all('.dd-arm'), disc=$('.dd-disc'), tray=$('.dd-tray')
  const machines=all('.dd-mech'), cards=all('.dd-stack button')
  const packs=all('.dd-tape'), flanges=all('.dd-flange')
  const sliders=all('[role="slider"]')
  const ring=$('.dd-ring'), thin=$('.dd-thin i'), vu=$('.dd-vu i')
  const wheelIndicator=$('.dd-wheel-menu > button svg')
  const wheelMenuEl=$('.dd-wheel-menu'), wheelRows=$('.dd-wheel-menu > div')
  const signal = new AbortController()
  const listen = (el,type,fn,options={})=>el.addEventListener(type,fn,{...options,signal:signal.signal})
  const preference = matchMedia('(prefers-reduced-motion: reduce)')
  const reduced={get matches(){return preference.matches||!motion}}
  const emit = (name,detail)=>element.dispatchEvent(new CustomEvent('dazz:'+name,{bubbles:true,detail}))
  const state = ()=>emit('state',{playing,screen,deck})
  if (!pages.includes(screen)) screen='player'
  if (!Object.hasOwn(decks,deck)) deck='vinyl'
  let base=full(screen)?'home':screen, song=songs[0], recent=[0,1,2,3,4,5]
  let height=844, scale=1, active=false, visible=false, destroyed=false
  let playing=false, audio, position=0, speed=1, accentIndex=0, waves=true, list=false
  let spin=0, motor=0, free=0, spool=[0,0], phase=0, lastWave=-1, lastFrame=0, raf=0
  let drag=null, lastWord=-1, lastLine=-1
  let traySwap=false, drawCards=[], drawCount=0, second=-1
  const fan=$('.dd-fan'), release=$('.dd-release')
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
  const wobble=spring(0,21,.78), slide=spring(0,16), flick=spring(0)
  // Park angle, travel to the lead-in groove and sweep to the run-out.
  const armAngles={vinyl:[-8.48,10.06,24.79],edge:[-90,9,21]}
  const sleeve=spring(0,18)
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
  let wheel=false, cursor=0, immersive=false, section=1, group=0, volume=75, bass=0, treble=0
  const inWheelMenu=()=>wheel&&(screen==='home'||screen==='library')
  let category=1, categoryIndex=0, detail=null, detailIndex=0
  const wheelLists=['title','album','artist'].map(field=>
    [...songs].sort((a,b)=>a[field].localeCompare(b[field])))
  let opened='', returnFocus, hold, selected=0, ejected=false, motion=true
  const liked=new Set(), playlist=new Set(), counts=songs.map(()=>0)
  const dock=spring(2,Math.sqrt(380),.86)
  const dockItems=all('.dd-carousel button')
  const overlay=$('.dd-overlay'), content=$('.dd-content')
  const updateButtons=(selector,fn)=>all(selector).forEach(b=>b.setAttribute('aria-pressed',fn(b)))
  function resize() {
    if (!root.clientWidth || !root.clientHeight) return
    const width=wheel?480:390
    height=wheel?640:clamp(width*root.clientHeight/root.clientWidth,compact?680:700,918)
    scale=Math.min(root.clientWidth/width,root.clientHeight/height)
    frame.style.width=width+'px'
    frame.style.height=height+'px'
    frame.style.transform=`translate(-50%,${wheel?'0':'-50%'}) scale(${scale})`
    root.style.setProperty('--dd-hit',Math.max(44,44/scale)+'px')
    root.classList.toggle('dd-short',height<790)
    const density=Math.min(2,Math.max(1,devicePixelRatio*scale))
    canvas.width=Math.round(width*density)
    canvas.height=Math.round(height*density)
    lastWave=-1
    moveSheet()
    wake()
  }
  let phoneDeck=deck
  function setDevice(mode) {
    if (destroyed) return
    if (wheel===(mode==='wheel')) return
    if (!wheel) phoneDeck=deck
    wheel=mode==='wheel'
    setDeck(wheel?'default':phoneDeck)
    root.classList.toggle('dd-dap',wheel)
    $('.dd-hardware').hidden=!wheel
    cursor=0
    category=1
    categoryIndex=0
    detail=null
    setScreen(wheel?'home':'player',true)
    resize()
  }
  function moveSheet() {
    const p=clamp(panel.x)
    sheet.style.transform=`translateY(${(height-150)*(1-panel.x)}px)`
    sheet.style.opacity=p
    main.style.opacity=1-p
    main.style.transform=`scale(${1-.06*p})`
    transport.style.transform=`translateX(${flick.x}px)`
  }
  function setScreen(name,initial=false) {
    if (!pages.includes(name) || destroyed) return
    closePanel()
    immersive=false
    root.classList.remove('dd-immersive')
    screen=name
    if (!full(name)) base=name
    panel.target=+full(name)
    main.inert=full(name)||inWheelMenu()
    sheet.inert=!full(name)
    wheelMenuEl.hidden=!inWheelMenu()
    if (name==='home') detail=null
    if (inWheelMenu()) wheelMenu()
    all('[data-page]').forEach(p=>p.hidden=p.dataset.page!==base)
    all('nav button').forEach((b,i)=>{
      const n=rail[i], current=n===(base==='draw'?'home':base)
      b.innerHTML=icon(current?'player':n)
      b.setAttribute('aria-label',current?'Open player. Hold for Draw':n[0].toUpperCase()+n.slice(1))
      b.setAttribute('aria-pressed',current)
    })
    root.dataset.screen=name
    root.classList.toggle('dd-reading',name==='lyrics')
    root.classList.toggle('dd-expanded',full(name))
    lines.inert=name!=='lyrics'
    stage.inert=name==='lyrics'
    updateButtons('[data-act=lyrics]',()=>name==='lyrics')
    if (name==='lyrics') centerLyrics()
    if (name==='draw') armDraw(0)
    if (initial || reduced.matches || wheel) {panel.snap(panel.target);moveSheet()}
    lastWave=-1
    state()
    wake()
  }
  function setDeck(name) {
    if (!Object.hasOwn(decks,name) || destroyed) return
    deck=name
    root.dataset.deck=name
    ejected=false
    root.classList.remove('dd-open')
    if (deck==='cd' && !traySwap) slide.snap(0)
    machines.forEach((m,i)=>{
      m.inert=m.dataset.mode!==name
      fades[i].target=+!m.inert
    })
    all('[data-act="studio"] small').forEach(el=>el.textContent=decks[name])
    updateButtons('[data-act^="deck-"]',b=>b.dataset.act==='deck-'+name)
    if (opened==='studio') preview()
    lastWave=-1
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
    $('.dd-top span').textContent=playing?'Processing':'Idle'
    wheelIndicator.firstElementChild.setAttribute('d',paths[playing?'play':'pause'])
    wheelIndicator.firstElementChild.setAttribute('fill','none')
    state()
    wake()
  }
  function pressAllowed() {
    return audio || !navigator.userActivation || navigator.userActivation.hasBeenActive
  }
  function play() {
    if (destroyed || playing || !pressAllowed()) return
    audio ??= instrument()
    audio.mix(volume,bass,treble)
    ejected=false
    root.classList.remove('dd-open')
    counts[song.index]++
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
    key('accent').querySelector('small').textContent=accents[accentIndex][0]
    key('waves').setAttribute('aria-checked',waves)
    key('waves').querySelector('small').textContent=waves?'On':'Off'
    key('speed').querySelector('small').textContent=!motion?'Off':speed===1?'Normal':speed>1?'Fast':'Slow'
    canvas.hidden=!waves
    lastWave=-1
    wake()
  }
  function likes() {
    updateButtons('[data-act="like"]',()=>liked.has(song.index))
  }
  function loadSong(index,initial=false) {
    const {title,artist,cover,accent,accent2,album}=song=songs[index]
    recent=[index,...recent.filter(i=>i!==index)]
    position=0
    lastLine=lastWord=second=-1
    all('[data-title]').forEach(el=>el.textContent=title)
    all('[data-artist]').forEach(el=>el.textContent=artist)
    all('[data-album]').forEach(el=>el.textContent=album)
    $('[data-byline]').textContent=artist+' — '+album
    all('.dd-hero > img,.dd-avatar img,.dd-mini img,.dd-poster img,.dd-grooves img,.dd-flange img,.dd-window img,.dd-backdrop img,.dd-bleed img').forEach(img=>img.src=cover)
    $('.dd-lead small').textContent=(index+1)+' of 6'
    if (inWheelMenu()) wheelMenu()
    $('.dd-recents').innerHTML=recent.map(i=>`<div>${button('song-'+i,'Play '+songs[i].title,null,art(i)+info(i))}${button('more-'+i,'More for '+songs[i].title,'more')}</div>`).join('')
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
    const wave=strips[0]
    // NowPlayingComponents.CenteredPlayheadSeekbar
    wave.innerHTML='<i></i>'.repeat(72)
    Array.from(wave.children).forEach((bar,i)=>{
      const a=Math.sin((i+1)*.42+index*.3), b=Math.cos((i+3)*.87)
      bar.style.height=(72*(.28+.68*Math.abs(a*.65+b*.35)))+'%'
    })
    strips[1].replaceChildren(...Array.from(wave.children, bar=>bar.cloneNode()))
    $('[data-duration]').textContent=time(song.duration)
    likes()
    theme()
    sync()
    if (screen==='lyrics') centerLyrics()
    emit('track',{index,title,artist,cover,accent,accent2})
  }
  function playTrack(i) {
    if (!Number.isInteger(i) || !songs[i] || destroyed) return
    const changed=song.index!==i
    if (changed) {loadSong(i);if (playing) counts[i]++}
    else position=0
    if (playing) audio.cue(song,position)
    else play()
    sync()
  }

  function centerLyrics() {
    if (screen!=='lyrics') return
    // The first and last verses still occupy three rows.
    const start=clamp(lastLine-1,0,13)
    lineButtons.forEach((b,i)=>b.hidden=i<start||i>start+2)
  }
  let drawnProgress=-1
  function sync() {
    const p=fraction()
    if (!pickup.held) pickup.target=playing ? 1+p : 0
    if (drawnProgress===p && lastWord>=0) return
    drawnProgress=p
    const line=Math.floor(p*16), words=lineWords[line]
    const n=Math.floor((p*16-line)*words.length)
    if (line!==lastLine || n!==lastWord) {
      if (line!==lastLine) {
        lineButtons[lastLine]?.removeAttribute('aria-current')
        lineWords[lastLine]?.[lastWord]?.classList.remove('dd-now')
        lineButtons[line].setAttribute('aria-current','true')
        lastLine=line
        centerLyrics()
      }
      lastWord=n
      words.forEach((w,i)=>w.className=i===n?'dd-now':'')
    }
    if (second!==Math.floor(position)) {
      second=Math.floor(position)
      all('[data-time]').forEach(el=>el.textContent=time(position))
      $('[data-remaining]').textContent='−'+time(song.duration-position)
      $('.dd-counter b').textContent=String(second).padStart(3,'0')
    }
    for (const el of sliders) {
      const val=String(Math.round(p*100))
      if (el.getAttribute('aria-valuenow')!==val) {
        el.setAttribute('aria-valuenow',val)
        el.setAttribute('aria-valuetext',time(position))
      }
    }
    const offset=`translateX(${-p*100}%)`
    for (const strip of strips) strip.style.transform=offset
    ring.style.setProperty('--progress',p*360+'deg')
    thin.style.setProperty('--progress',p*100+'%')
  }
  // FidelityComponents.XmbRibbonMath. Sample each crest and signed depth once.
  const ribbons=[
    [.50,.80,.45,0,.075,1.35,.30,1.1,.028,.70,.25,.4,.150,.55],
    [.53,.80,.40,.7,.085,1.25,.35,2.3,.030,.85,.30,2.2,.130,.38],
    [.56,.65,.35,1.5,.070,1.10,.25,.2,.034,.60,.20,4,.170,.26]
  ]
  function drawWaves() {
    const w=wheel?480:390,h=height,span=(w+h)/2.4
    const tint=full(screen)?'#fff':accent()
    ctx.setTransform(canvas.width/w,0,0,canvas.height/h,0,0)
    ctx.clearRect(0,0,w,h)
    ctx.strokeStyle=ctx.fillStyle=tint
    for(const [mid,f,s,t,a,rf,rs,rt,ra,tf,ts,tt,depth,opacity] of ribbons) {
      const points=[]
      for(let i=0;i<=64;i++) {
        const x=w*i/64, u=x/span*2*Math.PI
        const y=h*mid+span*(a*Math.sin(f*u-s*phase+t)+ra*Math.sin(rf*u-rs*phase+rt))
        points.push([x,y,span*depth*(.30+.70*Math.sin(tf*u-ts*phase+tt))])
      }
      for(let j=0;j<=12;j++) {
        ctx.beginPath()
        for(const [x,y,d] of points) ctx.lineTo(x,y+d*j/12)
        ctx.lineWidth=j===0?1.2:j===12?.8:7
        ctx.globalAlpha=opacity*(j===0?.77:j===12?.25:.1*(1-j/12)**2)
        ctx.stroke()
      }
    }
    for(let i=0;i<32;i++) {
      ctx.globalAlpha=.13+.09*Math.cos(phase*.5+i)
      ctx.beginPath()
      ctx.arc(mod(i*213.3+phase*3,w),mod(i*72.83-phase*(4+i%3),h),.55+i%3*.4,0,Math.PI*2)
      ctx.fill()
    }
    ctx.globalAlpha=1
  }
  function moveCards() {
    pile.rendered=pile.x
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
  function armDraw(count) {
    drawCount=count
    drawCards=[]
    $('.dd-picks').replaceChildren()
    $('.dd-win').replaceChildren()
    fan.hidden=false
    fan.disabled=!count
    fan.classList.toggle('dd-ready',!!count)
    $('.dd-pull').hidden=!!count
    release.hidden=!count
    release.textContent='Release '+count
    release.setAttribute('aria-label',release.textContent)
    if (count) release.focus({preventScroll:true})
    wake()
  }
  function pull(count) {
    if (!count) return
    release.hidden=true
    $('.dd-pull').hidden=false
    drawCount=0
    const picks=Array.from({length:count},()=>Math.floor(Math.random()*6))
    const best=Math.floor(Math.random()*count)
    $('.dd-fan').hidden=true
    $('.dd-win').innerHTML=art(picks[best])+info(picks[best])
    $('.dd-picks').innerHTML=picks.map((n,i)=>button('song-'+n,'Play '+songs[n].title,null,art(n),i===best?'class="dd-rare"':'')).join('')
    drawCards=all('.dd-picks button').map((el,i)=>({el,delay:i*.045,x:0,v:0,target:1,frequency:19,damping:.78,snap(x){this.target=this.x=x;this.v=0}}))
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
    if (deck==='vinyl' || deck==='edge') {
      const index=+(deck==='edge')
      const [park,lead,sweep]=armAngles[deck]
      const angle=park-(pickup.x<1?pickup.x*lead:lead+(pickup.x-1)*sweep)
      arms[index].style.transform=`rotate(${angle}deg)`
      records[index].style.transform=`rotate(${spin+wobble.x}deg)`
    }
    if (deck==='cd') {
      disc.style.transform=`rotate(${slide.x>.1?0:spin}deg)`
      tray.style.transform=`translateY(${slide.x*74}px)`
    }
    const packIndex={cassette:0,portable:2,reel:4}[deck]
    if (packIndex===undefined) return
    if (deck==='reel') {
      const path=tapePath(p)
      for (const line of tapeLines) line.setAttribute('d',path)
    }
    for(let i=0;i<2;i++){
      const r=Math.sqrt(.09+.756*(i?p:1-p))
      if (!reduced.matches) spool[i]=mod(spool[i]+motor*106*dt/r,360)
      const j=packIndex+i
      packs[j].style.transform=`scale(${r})`
      flanges[j].style.transform=`rotate(${spool[i]}deg)`
    }
    if (deck==='cassette') vu.style.setProperty('--level',!playing?'0%':(60+24*Math.sin(phase*6))+'%')
  }
  function tick(now) {
    raf=0
    if (!active) return
    const dt=lastFrame?clamp((now-lastFrame)/1000,0,.05):1/60
    lastFrame=now

    if (playing && !drag?.seeking) {
      position=audio.position()
      audio.pump()
    }
    sync()
    for(const s of springs) advance(s,dt*speed)
    moveSheet()
    machines.forEach((m,i)=>{
      if (m.parentElement!==stage) {
        fades[i].rendered=null
        m.removeAttribute('style')
        return
      }
      const f=fades[i].x
      if (fades[i].rendered===f) return
      fades[i].rendered=f
      m.style.opacity=clamp(f)
      m.style.transform='scale('+(.92+.08*f)+') translateY('+(1-f)*16+'px)'
      m.style.visibility=f<=0?'hidden':'visible'
    })
    if (full(screen) || panel.x>.01 || traySwap || opened==='studio') mechanics(dt)
    if (base==='library' && !list && pile.rendered!==pile.x) moveCards()
    if (screen==='draw') {
      fan.style.setProperty('--pull',sleeve.x+'px')
      fan.style.setProperty('--turn',sleeve.x*.32+'deg')
      for(const c of drawCards) {
        c.delay-=dt*speed
        if (c.delay<0 || reduced.matches) advance(c,dt*speed)
        c.el.style.transform=`translateY(${(1-c.x)*85}px) perspective(300px) rotateY(${(1-c.x)*90}deg) scale(${.6+.4*c.x})`
        c.el.style.opacity=clamp(c.x)
      }
    }
    updateDock()
    const showWaves=waves && screen!=='draw' && (screen!=='player'||deck==='default')
    canvas.hidden=!showWaves
    const flowing=showWaves && !reduced.matches
    if (!reduced.matches) phase+=dt*speed*(playing?2.25:.44)
    if (showWaves && (lastWave<0 || flowing && now-lastWave>=(playing?15:50))) {
      drawWaves()
      lastWave=now
    }
    if (playing || flowing ||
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

  function settings(i) {
    section=i
    all('.dd-scroll section').forEach((s,n)=>s.hidden=i!==n)
    $('.dd-scroll').scrollTop=0
    updateButtons('[data-act^="section-"]',b=>b.dataset.act==='section-'+i)
  }
  function library(i) {
    group=i
    updateButtons('[data-act^="group-"]',b=>b.dataset.act==='group-'+i)
    $('[data-page="library"] h2').textContent='6 '+['Tracks','Albums','Artists'][group]
    cards.forEach((c,j)=>{
      c.style.zIndex=cards.length-j
      const s=songs[j]
      c.querySelector('strong').textContent=[s.title,s.album,s.artist][i]
      c.querySelector('small').textContent=i===2?s.title:s.artist
    })
    $('.dd-list').innerHTML=songs.map((s,j)=>button('song-'+j,'Play '+s.title,null,art(j)+cards[j].querySelector('.dd-info').outerHTML)).join('')
  }
  // Each demo artist and album has one song. Keep the highlighted row when
  // returning from its tracks, just as the wheel layout does on the player.
  function wheelMenu() {
    const home=screen==='home'
    key('wheelback').hidden=home
    wheelMenuEl.querySelector('header strong').textContent=home?'Dazz It!':detail?
      (category===2?detail.album:detail.artist):menu[category]
    const row=(i,label,sub='',symbol='',image='')=>button('choose-'+i,
      label+(sub?', '+sub:''),symbol,image+'<span>'+label+(sub?'<small>'+sub+'</small>':'')+'</span>')
    if (home) {
      wheelRows.innerHTML=menu.map((label,i)=>row(i,label,i?'':song.title,symbols[i])).join('')
    } else if (detail) {
      wheelRows.innerHTML=row(0,'Play all','','play')+row(1,'Shuffle','','shuffle')+
        row(2,detail.title,detail.artist,null,art(detail.index))
    } else {
      wheelRows.innerHTML=wheelLists[category-1].map((s,i)=>row(i,
        [s.title,s.album,s.artist][category-1],category===3?s.album:s.artist,null,art(s.index))).join('')
    }
    highlightWheel()
  }
  function wheelIndex() {
    return screen==='home'?cursor:detail?detailIndex:categoryIndex
  }
  function highlightWheel() {
    const index=wheelIndex(), rows=wheelRows.children
    wheelMenuEl.querySelector('header small').textContent=`${index+1} of ${rows.length}`
    Array.from(rows).forEach((b,i)=>b.setAttribute('aria-pressed',i===index))
    const h=rows[index].offsetHeight
    wheelRows.scrollTop=clamp(wheelRows.scrollTop,(index+1)*h-wheelRows.clientHeight,index*h)
  }
  function wheelBack() {
    if (opened) closePanel()
    else if (screen==='library' && detail) {detail=null;wheelMenu()}
    else setScreen(screen==='lyrics'?'player':screen==='player'?base:'home')
  }
  function turn(n) {
    if (opened) {
      const options=all('.dd-overlay button:not([hidden]),.dd-overlay input').filter(el=>!el.closest('[inert]'))
      options[mod(options.indexOf(document.activeElement)+n,options.length)]?.focus()
    } else if (inWheelMenu()) {
      const index=mod(wheelIndex()+n,wheelRows.childElementCount)
      if (screen==='home') cursor=index
      else if (detail) detailIndex=index
      else categoryIndex=index
      highlightWheel()
    }
    else if (screen==='settings') settings(mod(section+n,sections.length))
    else if (screen==='lyrics') seek(fraction()+n/16)
    else if (screen==='player') {dock.target=clamp(dock.target+n,0,7);wake()}
  }
  function choose(i=wheelIndex()) {
    if (opened) {
      if (overlay.contains(document.activeElement)) document.activeElement.click()
      return
    }
    if (screen==='library') {
      if (detail) {
        detailIndex=i
        return activate('song-'+detail.index)
      }
      categoryIndex=i
      const item=wheelLists[category-1][i]
      if (category===1) return activate('song-'+item.index)
      detail=item
      detailIndex=0
      return wheelMenu()
    }
    if (screen==='settings') return showPanel('studio')
    if (screen==='draw') return drawCount?pull(drawCount):armDraw(10)
    if (screen==='player') return activate(actions[dock.target].toLowerCase())
    if (screen==='lyrics') return setScreen('player')
    cursor=i
    highlightWheel()
    if (i===5) return showPanel('playlist')
    if (i===4) return showPanel('genres')
    if (i>0 && i<4) {
      category=i
      categoryIndex=0
      setScreen('library')
      return
    }
    setScreen(i===0?'player':i===6?'settings':'draw')
  }
  function closePanel() {
    if (!opened) return
    restorePreview()
    opened=''
    overlay.hidden=true
    content.replaceChildren()
    for (const child of frame.children) if (child!==overlay) child.inert=false
    sheet.inert=!full(screen)
    main.inert=full(screen)||inWheelMenu()
    returnFocus?.focus({preventScroll:true})
  }
  function restorePreview() {
    const machine=$('.dd-preview .dd-mech')
    if (!machine) return
    stage.append(machine)
    machine.inert=machine.dataset.mode!==deck
  }
  function preview() {
    const target=$('.dd-preview')
    restorePreview()
    // Use the running mechanism so the preview follows playback and tape position.
    const machine=machines.find(m=>m.dataset.mode===deck)
    if (machine && deck!=='default') {
      machine.inert=true
      target.replaceChildren(machine)
    } else {
      const copy=$(deck==='default'?'.dd-bleed':'.dd-poster').cloneNode(true)
      copy.inert=true
      target.replaceChildren(copy)
    }
    target.dataset.preview=deck
  }
  function showPanel(kind,index=song.index) {
    if (!opened) returnFocus=document.activeElement
    selected=index
    const s=songs[index]
    const item=(a,label,symbol)=>button(a,label,symbol,label)
    const tracks=ids=>ids.map(i=>button('song-'+i,'Play '+songs[i].title,null,art(i)+info(i)+icon('play'))).join('')
    const range=(label,name,val,min,max)=>`<label>${label}<input type="range" data-${name} min="${min}" max="${max}" value="${val}"></label>`
    const order=recent.slice().sort((a,b)=>counts[b]-counts[a])
    const panels={
      studio:['Player UI Studio',()=>`<div class="dd-preview" aria-hidden="true"></div><div class="dd-chips">${Object.entries(decks).map(([id,label])=>item('deck-'+id,label)).join('')}</div>${item('open','Open player','player')}`],
      search:['Search',()=>'<input type="search" aria-label="Search tracks" placeholder="Title, artist or album">'+tracks(songs.map(s=>s.index))],
      queue:['Queue',()=>tracks(songs.map((_,i)=>mod(i+song.index,6)))],
      genres:['Genres',()=>'<p>Electronic</p>'+tracks(recent)],
      ranking:['Ranking',()=>order.map(i=>button('song-'+i,'Play '+songs[i].title,null,art(i)+info(i)+counts[i])).join('')],
      more:[s.title,()=>item('song-'+index,'Play','play')+item('like',liked.has(index)?'Unlike':'Like','like')+item('playlist','Playlist','playlist')+item('info','Track info','info')+item('share','Share','arrow')],
      playlist:['Playlist',()=>item('save',playlist.has(index)?'Remove '+s.title:'Add '+s.title,'playlist')+tracks([...playlist])],
      eq:['Equalizer',()=>range('Bass','bass',bass,-12,12)+range('Treble','treble',treble,-12,12)],
      volume:['Volume',()=>range('Volume','volume',volume,0,100)],
      output:['System output',()=>'<p>Browser mixer</p>'+range('Volume','volume',volume,0,100)],
      pipeline:['Signal path',()=>'<p>Synth → Equalizer → Volume → Browser mixer</p>'],
      info:[s.title,()=>art(index)+'<p>'+s.artist+' — '+s.album+'</p><p>'+s.bpm+' BPM　'+time(s.duration)+'</p>'],
      share:['Share',()=>'<p>'+s.title+' by '+s.artist+'</p><input readonly aria-label="Track link">'+item('copy','Copy link','playlist')]
    }
    const [title,body]=panels[kind]
    opened=kind
    $('#dd-heading').textContent=title
    restorePreview()
    content.innerHTML=body()
    content.scrollTop=0
    overlay.hidden=false
    for (const child of frame.children) if (child!==overlay) child.inert=true
    if (kind==='studio') {preview();updateButtons('[data-act^="deck-"]',b=>b.dataset.act==='deck-'+deck)}
    if (kind==='share') {
      const url=new URL('index.html',import.meta.url)
      url.searchParams.set('track',index)
      url.searchParams.set('deck',deck)
      content.querySelector('input').value=url.href
    }
    ;(content.querySelector('input:not([readonly])')||key('close')).focus({preventScroll:true})
  }
  listen(root,'input',e=>{
    const el=e.target
    if (el.type==='search') {
      const query=el.value.toLowerCase()
      all('.dd-content button').forEach((b,i)=>{
        const s=songs[i]
        b.hidden=![s.title,s.artist,s.album].join(' ').toLowerCase().includes(query)
      })
    } else {
      if ('volume' in el.dataset) {
        volume=+el.value
        root.style.setProperty('--volume',volume+'%')
        all('[data-volume]').forEach(v=>v.value=volume)
      }
      if ('bass' in el.dataset) bass=+el.value
      if ('treble' in el.dataset) treble=+el.value
      audio?.mix(volume,bass,treble)
    }
  })
  let renderedDock, targetDock
  function updateDock() {
    if (renderedDock===dock.x && targetDock===dock.target) return
    renderedDock=dock.x
    targetDock=dock.target
    dockItems.forEach((b,i)=>{
      const rel=i-dock.x, dist=Math.abs(rel), near=Math.min(1,dist), far=clamp(dist-1)
      b.style.transform=`translateX(${rel*100}%)`
      b.style.opacity=1-.48*near-.34*far
      b.firstChild.style.transform=`scale(${1.06-.18*near-.14*far})`
      b.classList.toggle('dd-focused',dist<.45)
      b.tabIndex=i===dock.target?0:-1
    })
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
      case 'nav': setScreen(id===(base==='draw'?'home':base)?'player':id);break
      case 'section': settings(+id);break
      case 'group': library(+id);break
      case 'open': setScreen('player');break
      case 'return': case 'wheelback': wheelBack();break
      case 'up': case 'down': turn(type==='up'?-1:1);break
      case 'choose': choose(+id);break
      case 'select': choose();break
      case 'expand': case 'restore':
        immersive=!immersive
        root.classList.toggle('dd-immersive',immersive)
        break
      case 'close': closePanel();break
      case 'copy': {
        const el=content.querySelector('input')
        el.select()
        navigator.clipboard?.writeText(el.value).then(()=>key('copy').textContent='Copied',()=>el.focus())
        break
      }
      case 'like': {
        const i=opened?selected:song.index
        if (liked.has(i)) liked.delete(i);else liked.add(i)
        closePanel()
        likes()
        break
      }
      case 'save':
        if (playlist.has(selected)) playlist.delete(selected);else playlist.add(selected)
        showPanel('playlist',selected)
        break
      case 'more': case 'playlist': case 'eq': case 'pipeline': case 'output': case 'volume':
      case 'queue': case 'info': case 'studio': case 'search': case 'share': case 'ranking':
        showPanel(type,id!==undefined?+id:opened?selected:song.index)
        break
      case 'prev': next(-1);break
      case 'next': next(1);break
      case 'shuffle': next(1+Math.floor(Math.random()*5));break
      case 'toggle': case 'record': toggle();break
      case 'stop': pause();seek(0);break
      case 'eject':
        if(deck!=='cd'){
          pause()
          ejected=!ejected
          root.classList.toggle('dd-open',ejected)
          break
        }
        if (traySwap) disc.firstChild.src=song.cover
        traySwap=false
        pause()
        slide.target=1-slide.target
        $('.dd-optical [data-act="eject"]').setAttribute('aria-label',slide.target?'Close tray':'Open tray')
        wake()
        break
      case 'song': playTrack(+id);setScreen('player');break
      case 'line': seek(+id/16);play();centerLyrics();break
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
      case 'speed':
        motion=speed!==.68
        speed=speed===1&&motion?1.45:speed>1?.68:1
        theme()
        break
      case 'accent': accentIndex=(accentIndex+1)%accents.length;theme();break
      case 'pull': armDraw(+id);break
      case 'release': pull(drawCount);break
      case 'dismiss': setScreen('home');break
      default: setScreen(type)
    }
  }
  listen(root,'click',e=>{
    if (suppress && e.detail) {suppress=false;return}
    const b=e.target.closest('button')
    if (e.target===overlay) closePanel()
    else if (b && b.dataset.act) {
      const index=dockItems.indexOf(b)
      if (index>=0) {dock.target=index;wake()}
      activate(b.dataset.act)
    } else if (e.target.closest('.dd-arm')) toggle()
    else if (e.target.closest('.dd-wheel')) seek(fraction()+.05)
  })
  listen(root,'keydown',e=>{
    const el=e.target, dir=['ArrowRight','ArrowUp'].includes(e.key)?1:['ArrowLeft','ArrowDown'].includes(e.key)?-1:0
    if (e.key==='Escape') {
      if (opened) closePanel()
      else if (immersive) activate('restore')
      else if (wheel) wheelBack()
      else setScreen(screen==='lyrics'?'player':base)
    } else if (opened && e.key==='Tab') {
      const items=all('.dd-overlay button:not([hidden]),.dd-overlay input').filter(b=>!b.closest('[inert]'))
      items[mod(items.indexOf(el)+(e.shiftKey?-1:1),items.length)].focus()
    } else if (el.matches('.dd-dial')) {
      if (dir) turn(['ArrowDown','ArrowRight'].includes(e.key)?1:-1)
      else if (e.key==='Enter'||e.key===' ') choose()
      else return
    } else if (el.matches('[role="slider"]')) {
      if (dir) seek(fraction()+dir*.05)
      else if (e.key==='Home' || e.key==='End') seek(+(e.key==='End'))
      else if (e.key===' ' || e.key==='Enter') toggle()
      else return
    } else if (el.closest('nav') && e.shiftKey && e.key==='Enter') setScreen('draw')
    else if (dir && el.dataset.act==='toggle') next(dir)
    else if (dir && el.closest('.dd-carousel')) {
      dock.target=clamp(dock.target+dir,0,7)
      dockItems[dock.target].focus({preventScroll:true})
      wake()
    } else if (dir && el.closest('.dd-stack')) {
      browse(pile.target+dir)
      cards[pile.target].inert=false
      cards[pile.target].focus({preventScroll:true})
    } else return
    e.preventDefault()
  })
  // Keep focus on the active choice when a physical key operates a sheet.
  listen($('.dd-hardware'),'mousedown',e=>{ if (opened) e.preventDefault() })
  listen($('.dd-dial'),'wheel',e=>{e.preventDefault();turn(Math.sign(e.deltaY))},{passive:false})
  listen(root,'contextmenu',e=>{if(e.target.closest('nav button'))e.preventDefault()})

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
    if (e.target.closest('nav [aria-pressed="true"]')) {
      hold=setTimeout(()=>{suppress=true;setScreen('draw')},520)
    }
    if (e.target.closest('input,button:disabled')) return
    const el=e.target.closest('[data-drag]')
    if (!el) return
    const kind=el.dataset.drag
    const box=(kind==='arm'?el.previousElementSibling:el).getBoundingClientRect()
    const d=drag={kind,el,id:e.pointerId,x:e.clientX,y:e.clientY,box,progress:fraction(),
      cx:box.left+box.width/2,cy:box.top+box.height/2,start:0,dx:0,dy:0,vx:0,vy:0,
      turn:0,t:e.timeStamp,locked:false,spin,arm:pickup.x}
    d.angle=rotary(e,d)
    if (kind==='dial') d.steps=0
    if (kind==='arm') d.angles=armAngles[deck]
    if (kind==='dock') {d.spring=dock;d.start=dock.x;dock.held=true}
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
          ['cards','play','seek','timeline','swap','dock'].includes(d.kind) && Math.abs(dy)>Math.abs(dx)) return end(e,true)
      d.locked=true
      d.el.setPointerCapture(e.pointerId)
      if (d.kind==='record' && !playing) {d.kind='recordFree';free=0}
      if (d.kind==='arm') pickup.held=true
      d.seeking=['arm','reel','seek','timeline'].includes(d.kind)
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
      case 'dial': {
        const steps=Math.trunc(d.turn/28)
        if (steps!==d.steps) turn(steps-d.steps)
        d.steps=steps
        break
      }
      case 'dock': dock.x=resist(d.start-dx*5*scale/d.box.width,7);updateDock();break
      case 'sleeve': sleeve.snap(100*resist(dy/100,1));break
      case 'seek': seek(d.progress-dx*scale/(1.1*d.box.width),false);break
      case 'timeline': seek((e.clientX-d.box.left)/d.box.width,false);break
      case 'reel':
        seek(d.progress+d.turn/540,false)
        spool=spool.map(v=>v+delta*57.3)
        break
      case 'arm': {
        const [,lead,sweep]=d.angles
        const start=d.arm<1?d.arm*lead:lead+(d.arm-1)*sweep
        const angle=clamp(start-d.turn,0,lead+sweep)
        pickup.x=angle<lead?angle/lead:1+(angle-lead)/sweep
        if (pickup.x>=1) seek(pickup.x-1,false)
        break
      }
    }
    wake()
  }
  function end(e,cancel=false) {
    clearTimeout(hold)
    const d=drag
    if (!d || d.id!==e.pointerId) return
    drag=null
    if (d.spring) d.spring.held=false
    clearTimeout(hold)
    if (!d.locked) {
      if (!cancel && ['seek','timeline'].includes(d.kind)) seek((e.clientX-d.box.left)/d.box.width)
      wake()
      return
    }
    suppress=true
    const fresh=e.timeStamp-d.t<90 && !cancel
    if (d.kind==='sheet') {
      panel.v=fresh?clamp(-d.vy/(height-150),-5,5):0
      const expand=cancel?full(screen):panel.x+.499*panel.v>.5
      setScreen(expand?(screen==='lyrics'?'lyrics':'player'):base)
    } else if (d.kind==='sleeve') {
      if (!cancel && d.dy>0 && d.dy+(fresh ? .499*d.vy : 0)>=100) pull(drawCount)
      sleeve.target=0
    } else if (d.kind==='cards') {
      pile.v=fresh?clamp(-d.vx/303,-6,6):0
      browse(cancel?pile.target:Math.round(pile.x+.499*pile.v))
    } else if (d.kind==='dock') {
      const v=fresh?-d.vx*scale/d.box.width*5:0
      dock.v=clamp(v,-12,12)
      dock.target=clamp(Math.round(dock.x+Math.sign(v)*(.22*Math.abs(v)+.045*Math.abs(v)**1.45)),0,7)
    } else if (d.kind==='lyrics' && !cancel && Math.abs(d.dy)>25) {
      if (d.dy<0 && !immersive) activate('expand')
      if (d.dy>0) immersive?activate('restore'):setScreen('player')
    } else if (d.kind==='swap' && !cancel && Math.abs(d.dx)>40) next(-Math.sign(d.dx))
    else if (d.kind==='play') {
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
  listen(preference,'change',()=>{free=0;motor=0;lastWave=-1;wake()})
  const resizeObserver=new ResizeObserver(resize)
  const observer=new IntersectionObserver(([entry])=>{visible=entry.isIntersecting;visibility()})
  resizeObserver.observe(root)
  observer.observe(root)
  updateTransport()
  $('.dd-top strong').textContent='Synth'
  activate('cards')
  settings(1)
  library(0)
  all('[data-volume]').forEach(v=>v.value=volume)
  loadSong(songs[+track]?+track:0,true)
  resize()
  setScreen(screen,true)
  setDeck(deck)
  if (device==='wheel') setDevice(device)
  function destroy() {
    destroyed=true
    clearTimeout(hold)
    signal.abort()
    cancelAnimationFrame(raf)
    observer.disconnect()
    resizeObserver.disconnect()
    audio?.close()
    root.remove()
  }
  return {setDevice,setScreen,setDeck,playTrack,play,pause,destroy}
}

const standalone=document.querySelector('[data-dazz-standalone]')
if (standalone) mountDazzDemo(standalone,Object.fromEntries(new URLSearchParams(location.search)))
