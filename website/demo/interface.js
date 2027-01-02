import {machines, dazzle} from './decks.js'

export const actions=['Lyrics','Queue','Like','Playlist','EQ','Output','Pipeline','Info']
export const sections=['Appearance','Audio','Playback']
export const rail=['home','library','settings']
export const menu=['Now Playing','Music','Albums','Artists','Genres','Playlists','Settings','Draw']
export const symbols=['now','note','album','person','categories','collection','settings','draw']

export function markup(kit) {
  const {button:b,art,info,playKey,slider,icon,songs,time}=kit
  const k=(name,label)=>b(name,label,name)

  const cards=songs.map((s,i)=>b('song-'+i,'Play '+s.title+' by '+s.artist,null,art(i)+info(i)+
    `<span class="dd-length"><b>SYNTH</b>　${time(s.duration)}</span>`)).join('')
  const row=(id,label,sub,symbol=id)=>b(id,label,symbol,
    `<span class="dd-info"><strong>${label}</strong><small>${sub}</small></span>`+
    (id==='waves'?'<i></i>':icon('right')),id==='waves'?'role="switch"':'')
  const tabs=(prefix,items)=>`<div class="dd-segments">${items.map((n,i)=>b(prefix+'-'+i,n,null,n)).join('')}</div>`
  return `<div class="dd-frame">
    <div class="dd-backdrop">${art(0)}</div>
    <div class="dd-bleed">${art(0)}</div>
    <canvas aria-hidden="true" width="780" height="1680"></canvas>
    <div class="dd-main">
      <div data-page="home">
        <div class="dd-hero">
          ${art(0)}
          <span class="dd-mark"><img alt="Dazz It!" src="${new URL('../assets/img/icon-192.webp',import.meta.url).href}"></span>
          ${b('player','Now playing',null,art(0),'class="dd-avatar"')}
          <div class="dd-lead"><h2>Dazz Wazzit!</h2>
            ${b('player','View player',null,'View'+icon('arrow'))}${b('share','Share',null,'Share')}${b('ranking','Ranking',null,'Ranking')}
            <small></small>
          </div>
        </div>
        <h3>Recents</h3><div class="dd-recents"></div>
      </div>
      <div data-page="library">
        <h2>6 Tracks</h2>
        <div class="dd-switch">${b('cards','Cards',null,'Cards')}${b('list','List',null,'List')}<small></small></div>
        <div class="dd-stack" data-drag="cards">${cards}</div>
        <div class="dd-browse">${b('back','Previous card','left')}<span></span>${b('forward','Next card','right')}</div>
        <div class="dd-list"></div>
        ${tabs('group',['Music','Albums','Artists'])}
      </div>
      <div data-page="draw">
        <header><h2>Dazz Draw</h2>${b('dismiss','Close Draw','close')}</header>
        <div class="dd-drawbody">
          <button type="button" class="dd-fan" data-drag="sleeve" data-act="release" aria-label="Pull down or tap to release">
            ${[4,3,2,1].map(art).join('')}<i></i>${art(0)}
          </button>
          <div class="dd-win" aria-live="polite"></div>
          <div class="dd-picks"></div>
          <div class="dd-pull">${b('pull-1','Pull 1',null,'Pull 1')}${b('pull-10','Pull 10',null,'Pull 10')}</div>
          ${b('release','Release',null,'Release','class="dd-release" hidden')}
        </div>
      </div>
      <div data-page="settings">
        <div class="dd-scroll"><h2>Settings</h2>
          <section><h3>Appearance</h3>
            <h4>Player</h4><div class="dd-group">${row('studio','Player UI Studio','','player')}</div>
            <h4>Display</h4><div class="dd-group">${row('accent','Accent','','draw')}${row('waves','Waves','','eq')}${row('speed','Motion','','next')}</div>
          </section>
          <section><h3>Audio</h3>
            <h4>Sound</h4><div class="dd-group">${row('eq','Equalizer','Bass and treble')}</div>
            <h4>Playback</h4><div class="dd-group">${row('volume','Volume','Playback level','loud')}${row('pipeline','Signal path','Synth to speakers')}</div>
            <h4>Output</h4><div class="dd-group">${row('output','System output','Browser mixer')}</div>
          </section>
          <section><h3>Playback</h3><h4>Player</h4>
            <div class="dd-group">${row('studio','Player UI Studio','','player')}${row('queue','Queue','6 tracks')}${row('playlist','Playlist','Saved tracks')}</div>
          </section>
        </div>
        ${tabs('section',sections.map((n,i)=>n)).replace(/>(Appearance|Audio|Playback)<\/button>/g,(_,s)=>'>'+icon(['genres','output','headphones'][sections.indexOf(s)])+'</button>')}
      </div>
      <div class="dd-mini">
        ${k('search','Search')}
        <div class="dd-pill">${b('player','Expand player',null,`<span class="dd-ring">${art(0)}</span><span class="dd-info"><strong data-title></strong><small data-artist></small></span>`,'data-drag="sheet"')}
          ${k('shuffle','Shuffle')}${playKey()}</div>
      </div>
      <nav aria-label="Demo navigation">${rail.map(n=>b('nav-'+n,n,n)).join('')}</nav>
    </div>
    <div class="dd-wheel-menu"><header>${b('wheelback','Back','left')}<strong></strong><small></small></header><div></div>
      ${b('player','Now playing','player','<span data-title></span><span data-artist></span>')}</div>
    <div class="dd-sheet">
      <div class="dd-stage" data-drag="swap">${machines(kit)}</div>
      <div class="dd-top" data-drag="sheet"><span></span><strong></strong></div>
      <div class="dd-lines" data-drag="lyrics" aria-label="Lyrics"></div>
      <div class="dd-standard">
        ${b('player','Minimize player',null,'<strong data-title></strong><small data-byline></small>','class="dd-meta" data-drag="sheet"')}
        <div class="dd-dock">${k('expand','Full screen')}
          <div class="dd-carousel" data-drag="dock">${actions.map(label=>b(label.toLowerCase(),label,null,'<span>'+icon(label.toLowerCase())+label+'</span>')).join('')}</div>
          ${k('more','More actions')}</div>
        <div class="dd-seek" data-drag="seek" ${slider('Track position')}>
          <div class="dd-waveform"><div><span></span></div><div><span></span></div></div><i></i>
          <small data-time></small><small data-duration></small>
        </div>
        <div class="dd-controls">${k('collapse','Minimize player')}${k('home','Home')}${k('queue','Queue')}${k('shuffle','Shuffle')}<div class="dd-transport">${playKey()}</div></div>
      </div>
      ${dazzle(kit)}
      ${b('restore','Exit full screen','collapse')}
    </div>
    <div class="dd-overlay" hidden><div role="dialog" aria-modal="true" aria-labelledby="dd-heading">
      <header><strong id="dd-heading"></strong>${k('close','Close')}</header><div class="dd-content"></div>
    </div></div>
  </div>
  <div class="dd-hardware" hidden>
    ${k('return','Back')}${b('toggle','Play','play')}
    <div class="dd-dial" data-drag="dial" role="group" tabindex="0" aria-label="Scroll wheel. Use arrow keys to move and Enter to select">
      ${k('up','Up')}${k('down','Down')}${k('prev','Previous track')}${k('next','Next track')}${k('select','Select')}
    </div>
  </div>`
}
