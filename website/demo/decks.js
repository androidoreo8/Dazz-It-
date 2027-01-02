// Artwork and hit areas share coordinates. Ratios follow the portrait layouts
// in VinylNowPlayingScreen, VinylEdgeNowPlayingScreen and CdTrayNowPlayingScreen.
export const decks = {
  default:'Default', dazzle:'Dazzle', vinyl:'Full Platter', edge:'Edge Deck',
  cassette:'Classic Cassette', portable:'Portable Cassette', reel:'Open Reel', cd:'CD Tray'
}

export function machines({button,slider,art,icon,playKey}) {
  const key = (name,label) => button(name,label,name)
  const keys = (portable=false) => `<div class="dd-keys">
    ${portable ? key('studio','Player UI Studio')+key('queue','Queue') : ''}
    ${key('prev','Previous track')}${portable?'':playKey()}${key('next','Next track')}${key('stop','Stop')}
    ${portable ? playKey()+'<small data-time></small>' : key('eject','Eject')}
  </div>`
  const vinyl = `<div class="dd-turntable">
    ${button('record','Spin record or toggle playback',null,`<span class="dd-grooves">${art(0)}</span>`,'data-drag="record"')}
    <div class="dd-pivot"></div>
    <div class="dd-arm" ${slider('Tonearm, drag to seek or press to lift')} data-drag="arm">
      <svg viewBox="0 0 250 90" aria-hidden="true">
        <path d="M0 45H108C160 45 170 69 206 48L225 39" />
      </svg>
      <i class="dd-weight"></i><i class="dd-head"></i><i class="dd-bearing"></i>
    </div>
  </div>`
  const spools = (open=false) => ['Supply','Take-up'].map((label,i)=>`
    <div class="dd-wheel" data-drag="reel" ${slider(label+' reel')}>
      <div class="dd-tape"></div><div class="dd-flange">${open && !i ? art(0):''}</div>
    </div>`).join('')
  const tape = portable => `<div class="dd-machine">
    <div class="dd-face">
      ${portable?'<div class="dd-paper">Ⓐ　<b data-album></b><br>　　 <span data-artist></span></div>':''}
      <div class="dd-window">${art(0)}${spools()}</div>
      ${portable?'<small><b data-title></b> — <span data-artist></span></small>':'<div class="dd-foot"></div>'}
      <i></i><i></i><i></i><i></i>
    </div>
    ${portable ? button('eject','Eject','eject','EJECT')+'<label>VOLUME<input type="range" aria-label="Volume" data-volume min="0" max="100"></label>' : '<div class="dd-vu">VU<i></i></div>'}
    ${keys(portable)}
  </div>`
  const reel = `<div class="dd-reels">
    <svg viewBox="0 0 390 340" aria-hidden="true"><path class="dd-path"/><path class="dd-edge"/></svg>
    ${spools(true)}<i></i><i></i><div class="dd-counter"><b></b></div>
  </div>`
  const cd = `<div class="dd-optical">
    <div class="dd-tray">${button('record','Play or pause disc',null,art(0),'class="dd-disc"')}</div>
    ${keys()}
  </div>`
  return Object.entries({default:'',vinyl,edge:vinyl,cassette:tape(false),portable:tape(true),reel,cd})
    .map(([mode,body])=>`<div class="dd-mech" data-mode="${mode}">${body}</div>`).join('')
}

// OpenReelArt.tapeTangent. Keep the line on the moving pack as tape transfers.
export function tapePath(progress) {
  const tangent=(x,y,gx,gy,r,sign)=>{
    const a=Math.atan2(gy-y,gx-x)+sign*Math.acos(r/Math.hypot(gx-x,gy-y))
    return `${x+r*Math.cos(a)} ${y+r*Math.sin(a)}`
  }
  const r=p=>88*Math.sqrt(.09+.756*p)
  return `M${tangent(113,98,58,310,r(1-progress),-1)} L58 310 156 313 232 283 ${tangent(277,199,232,283,r(progress),1)}`
}

export function dazzle({button,art,playKey,slider,icon}) {
  return `<div class="dd-dazzle">
    ${button('collapse','Minimize player',null,'<i></i>','data-drag="sheet"')}
    <div class="dd-poster" data-drag="swap">${art(0)}</div>
    <div class="dd-track"><span class="dd-info"><strong data-title></strong><small data-artist></small></span>
      ${button('like','Like','like')}${button('more','More','more')}</div>
    <div class="dd-thin" data-drag="timeline" ${slider('Track position')}><i></i>
      <small data-time></small><small>SYNTH</small><small data-remaining></small>
    </div>
    <div class="dd-skip">${button('prev','Previous track','rewind')}${playKey()}${button('next','Next track','forward')}</div>
    <label>${icon('quiet')}<input type="range" data-volume aria-label="Volume" min="0" max="100">${icon('loud')}</label>
    <div class="dd-bottom">${button('collapse','Minimize player','down')}${button('expand','Full screen','expand')}${button('lyrics','Lyrics','lyrics')}${button('output','Output','output')}${button('queue','Queue','queue')}</div>
  </div>`
}
