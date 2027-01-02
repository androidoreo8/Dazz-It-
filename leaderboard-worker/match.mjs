import { rounds, scoreRound } from "./dazz-off.mjs";

// Original clues for familiar songs. No recordings, lyrics or library metadata.
const songs = [
  ["Jingle Bells", "Which song takes you on a snowy sleigh ride?"],
  ["Silent Night", "Which carol describes a peaceful night with a sleeping child?"],
  ["Old MacDonald", "Whose farm is full of noisy animals?"],
  ["Three Blind Mice", "Which trio runs into trouble with a farmer’s wife?"],
  ["The Itsy Bitsy Spider", "Who tries climbing a pipe again after a downpour?"],
  ["London Bridge", "Which crossing needs rebuilding in a singing game?"],
  ["Auld Lang Syne", "Which song remembers old friends at midnight on New Year’s Eve?"],
  ["Row Your Boat", "Which round takes you downstream in a small craft?"],
  ["Baa Baa Black Sheep", "Which song divides wool among three people?"],
  ["Mary Had a Little Lamb", "Which song brings a woolly visitor to school?"],
  ["Frère Jacques", "Which sleeper misses the morning bells?"],
  ["Yankee Doodle", "Which rider decorates a hat with a feather?"],
  ["Oh! Susanna", "Which traveler carries a banjo from Alabama?"],
  ["Happy Birthday", "Which song usually ends with someone blowing out candles?"],
  ["Rock-a-bye Baby", "Which lullaby puts a cradle high in a tree?"],
  ["Hickory Dickory Dock", "Which song sends a mouse up a clock?"],
  ["Jack and Jill", "Which pair goes uphill for water?"],
  ["Humpty Dumpty", "Who falls from a wall and needs help from the king’s men?"],
  ["The Muffin Man", "Which baker lives on Drury Lane?"],
  ["Hot Cross Buns", "Which song advertises spiced bread for pennies?"],
];

function shuffle(items) {
  const random = crypto.getRandomValues(new Uint32Array(items.length));
  for (let i = items.length - 1; i > 0; i--) {
    const j = random[i] % (i + 1);
    [items[i], items[j]] = [items[j], items[i]];
  }
  return items;
}

function deck() {
  return shuffle([...songs]).slice(0, rounds).map(([title, clue]) => {
    const others = shuffle(songs.map(([name]) => name).filter(name => name !== title));
    const choices = shuffle([title, ...others.slice(0, 3)]);
    return { clue, choices, correct: choices.indexOf(title), tier: 0, nonce: crypto.randomUUID() };
  });
}

const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
export const alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
const codePattern = new RegExp("^[" + alphabet + "]{8}$");

export function parseCommand(body) {
  if (typeof body !== "string" || body.length > 256) return null;
  let m;
  try { m = JSON.parse(body); } catch { return null; }
  if (m?.v !== 2) return null;
  const wire = { v: 2, action: m.action };
  switch (m.action) {
    case "create":
    case "find":
      break;
    case "join":
    case "status":
    case "leave":
    case "answer":
      if (typeof m.code !== "string" || !codePattern.test(m.code)) return null;
      wire.code = m.code;
      if (m.action === "join") break;
      if (typeof m.room !== "string" || !uuid.test(m.room)) return null;
      wire.room = m.room;
      if (m.action === "answer") {
        if (typeof m.nonce !== "string" || !uuid.test(m.nonce) ||
            !Number.isInteger(m.turn) || m.turn < 0 || m.turn >= rounds ||
            !Number.isInteger(m.choice) || m.choice < 0 || m.choice > 3) return null;
        Object.assign(wire, { turn: m.turn, nonce: m.nonce, choice: m.choice });
      }
      break;
    default: return null;
  }
  return JSON.stringify(wire) === body ? wire : null;
}

const grace = 20_000;
const duration = 15_000;

function player(uid, seen) {
  return { uid, seen, choice: null, streak: 0, score: 0 };
}

export function openMatch(code, band, uid, now) {
  return {
    room: crypto.randomUUID(), code, band, state: "waiting", turn: 0,
    players: [player(uid, now)], last: now, deadline: now + 120_000,
  };
}

function end(game, state, now) {
  game.state = state;
  game.deadline = now + 60_000;
  delete game.deck;
}

function next(game, at) {
  scoreRound(game.players, game.deck[game.turn]);
  if (++game.turn === rounds) end(game, "finished", at);
  else game.deadline = at + duration;
}

export function wakeAt(game) {
  return game.state === "active" || game.state === "waiting"
    ? Math.min(game.deadline, ...game.players.map(p => p.seen + grace))
    : game.deadline;
}

// Apply overdue events in order, even after a delayed alarm. A timeout is a miss.
export function advance(game, now) {
  if (now < game.last) return false;
  game.last = now;
  while (wakeAt(game) <= now) {
    if (game.state === "finished" || game.state === "closed") return false;
    const at = wakeAt(game);
    if (game.state === "active" && game.players.every(p => p.seen + grace > at)) {
      next(game, at);
    } else {
      end(game, "closed", at);
    }
  }
  return true;
}

// Called only after advance. The Worker supplies the authenticated uid and band.
export function apply(game, uid, m, now) {
  if (game.code !== m.code) return false;
  const p = game.players.find(p => p.uid === uid);
  if (m.action === "join") {
    if (game.state !== "waiting" || game.band !== m.band || p) return false;
    game.players.push(player(uid, now));
    game.deck = deck();
    game.state = "active";
    game.deadline = now + duration;
    return true;
  }
  if (!p || game.room !== m.room) return false;
  if (m.action === "leave") {
    if (game.state === "active" || game.state === "waiting") end(game, "closed", now);
    return true;
  }
  if (m.action === "answer") {
    if (game.state !== "active" || game.turn !== m.turn ||
        game.deck[game.turn].nonce !== m.nonce || p.choice !== null) return false;
    p.choice = m.choice;
    if (game.players.every(it => it.choice !== null)) next(game, now);
  } else if (m.action !== "status") return false;
  p.seen = now;
  return true;
}

export function snapshot(game, uid, now) {
  const { code, room, state, turn, deadline } = game;
  const me = game.players.find(p => p.uid === uid);
  if (!me) throw new Error("Not a participant");
  const view = { v: 2, code, room, state, turn, remaining: deadline - now };
  if (state === "active") {
    const { nonce, clue, choices } = game.deck[turn];
    Object.assign(view, { nonce, clue, choices, answered: me.choice !== null });
  } else if (state === "finished") {
    view.mine = me.score;
    view.theirs = game.players.find(p => p !== me).score;
  }
  return view;
}
