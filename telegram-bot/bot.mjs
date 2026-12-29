// Telegram → Pallino: every message its owner sends the bot becomes a task.
//
// The first line is the title, the rest is the description. If the key reaches more than one space, the bot asks which
// with a button for each, and makes the task once one is chosen. A 👍 on the message means the task is saved.
// It asks Telegram for new messages (long polling), so nothing has to be reachable from the internet, and it needs
// nothing but Node 22 or later.
//
//   TELEGRAM_TOKEN     the bot's token, from @BotFather
//   TELEGRAM_OWNER_ID  your numeric Telegram ID: everyone else is ignored
//   PALLINO_KEY        an API key of Pallino that may create tasks
//   PALLINO_SPACE      a space's name, to put every task there; without, a key for more than one makes the bot ask
//   PALLINO_URL        another server than https://cloud.pallino.me

const env = process.env;
const TELEGRAM_API = env.TELEGRAM_API || "https://api.telegram.org";
const PALLINO_URL = (env.PALLINO_URL || "https://cloud.pallino.me").replace(/\/+$/, "");
const TOKEN = (env.TELEGRAM_TOKEN || "").trim();
const OWNER = (env.TELEGRAM_OWNER_ID || "").trim();
const KEY = (env.PALLINO_KEY || "").trim();
const SPACE = (env.PALLINO_SPACE || "").trim();

const POLL_SECONDS = 50; // how long Telegram holds a request open while there is nothing new
const MAX_TITLE = 500; // characters, the limit of Pallino

const stop = new AbortController();
for (const signal of ["SIGINT", "SIGTERM"]) process.on(signal, () => stop.abort());

const log = (...words) => console.log(new Date().toISOString(), ...words);

/** A setting is wrong: trying again is no use until it is changed. */
class SetupError extends Error {}

/** Telegram or Pallino said no. `again`: the same request may work later. */
class Refused extends Error {
  constructor(message, status, again, waitSeconds = 0) {
    super(message);
    Object.assign(this, { status, again, waitSeconds });
  }
}

function sleep(seconds) {
  return new Promise((done) => {
    if (stop.signal.aborted) return done();
    const end = () => {
      clearTimeout(timer);
      stop.signal.removeEventListener("abort", end);
      done();
    };
    const timer = setTimeout(end, seconds * 1000);
    stop.signal.addEventListener("abort", end);
  });
}

async function request(service, url, options, signal) {
  let response, body;
  try {
    response = await fetch(url, { ...options, signal });
    body = await response.json().catch(() => null);
  } catch (e) {
    // never the URL: Telegram's has the token in it
    throw new Refused(`${service} non raggiungibile (${e.cause?.code || e.name})`, 0, true);
  }
  return { status: response.status, headers: response.headers, body };
}

async function telegram(method, params = {}, { seconds = 15, stoppable = false } = {}) {
  const timeout = AbortSignal.timeout(seconds * 1000);
  const { status, body } = await request(
    "Telegram",
    `${TELEGRAM_API}/bot${TOKEN}/${method}`,
    { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(params) },
    stoppable ? AbortSignal.any([timeout, stop.signal]) : timeout,
  );
  if (status === 401 || status === 404) throw new SetupError("Telegram rifiuta il token: controlla TELEGRAM_TOKEN");
  if (body?.ok) return body.result;
  const again = status === 409 || status === 429 || status >= 500;
  throw new Refused(`Telegram ${status}: ${body?.description || "risposta non valida"}`, status, again, body?.parameters?.retry_after);
}

async function pallino(method, path, json) {
  const { status, headers, body } = await request(
    "Pallino",
    PALLINO_URL + path,
    {
      method,
      headers: { Authorization: `Bearer ${KEY}`, "Content-Type": "application/json", "User-Agent": "pallino-telegram-bot/1" },
      body: json && JSON.stringify(json),
    },
    AbortSignal.timeout(15_000),
  );
  if (status >= 200 && status < 300 && body) return body;
  const { code, field } = body?.error || {};
  const reason = status === 401 ? "chiave API non valida, scaduta o revocata" : [code, field].filter(Boolean).join(", ") || "risposta non valida";
  throw new Refused(`Pallino ${status}: ${reason}`, status, status === 429 || status >= 500, Number(headers.get("Retry-After")) || 0);
}

/** Does it, and does it again for as long as the failure is one that passes. */
async function insist(work, onTrouble = async () => {}) {
  for (let attempt = 1; ; attempt++) {
    try {
      return await work();
    } catch (e) {
      if (!(e instanceof Refused) || !e.again || stop.signal.aborted) throw e;
      log(e.message);
      if (attempt === 3) await onTrouble();
      await sleep(e.waitSeconds || Math.min(2 ** attempt, 60));
      if (stop.signal.aborted) throw e;
    }
  }
}

/** The spaces the key may create tasks in, as they are now. With PALLINO_SPACE, only that one. */
async function findSpaces(onTrouble) {
  const { spaces } = await insist(() => pallino("GET", "/v1/agent/spaces"), onTrouble);
  const usable = spaces.filter((s) => s.actions?.task?.includes("create"));
  if (!usable.length) throw new SetupError("La chiave di Pallino non può creare task in nessuno spazio");
  if (!SPACE) return usable;
  const found = usable.filter((s) => s.id === SPACE || s.name.toLowerCase() === SPACE.toLowerCase());
  if (found.length === 1) return found;
  throw new SetupError(`PALLINO_SPACE non indica uno spazio solo fra quelli della chiave: ${names(usable)}`);
}

const names = (spaces) => spaces.map((s) => `«${s.name}»`).join(", ");

/** The first line is the title, the rest the description. A first line too long for a title is kept whole below it. */
function taskFrom(text) {
  const clean = text.replace(/\r\n?/g, "\n").replaceAll("\0", "").trim();
  const [first, ...rest] = clean.split("\n");
  const title = first.trim();
  const letters = [...title];
  if (letters.length > MAX_TITLE) return { title: letters.slice(0, MAX_TITLE - 1).join("") + "…", desc: clean };
  return { title, desc: rest.join("\n").trim() };
}

// the one check that keeps strangers out: Telegram vouches for from.id, nobody can choose theirs
const isOwner = (from, chat) => String(from?.id) === OWNER && chat?.type === "private";

const send = (message, text, more = {}) =>
  telegram("sendMessage", {
    chat_id: message.chat.id,
    text,
    reply_parameters: { message_id: message.message_id, allow_sending_without_reply: true },
    ...more,
  });

const reply = (message, text) => send(message, text).catch((e) => log("risposta non inviata:", e.message));

const trouble = (message) => () => reply(message, "Pallino non risponde. Continuo a riprovare.");

/** A task that can't be made is told in the chat; stopping isn't a refusal, and leaves the update with Telegram. */
async function orTell(message, work) {
  try {
    return await work();
  } catch (e) {
    if (!(e instanceof SetupError) && (!(e instanceof Refused) || e.again)) throw e;
    log("task non creata:", e.message);
    await reply(message, `Task non creata. ${e.message}`);
  }
}

/** Makes the task a message asks for and puts 👍 on it. */
async function save(message, spaceId) {
  await insist(() => pallino("POST", `/v1/agent/spaces/${spaceId}/tasks`, taskFrom(message.text)), trouble(message));
  log("task creata");
  await telegram("setMessageReaction", {
    chat_id: message.chat.id,
    message_id: message.message_id,
    reaction: [{ type: "emoji", emoji: "👍" }],
  }).catch(() => reply(message, "Task creata 👍"));
}

async function onMessage(message) {
  if (!isOwner(message.from, message.chat)) return log("ignorato un messaggio che non è del proprietario");
  const text = message.text?.trim();
  if (!text) return reply(message, "Per ora leggo solo il testo: non ho creato nessuna task.");
  await orTell(message, async () => {
    const spaces = await findSpaces(trouble(message));
    if (/^\/(start|help)\b/.test(text)) {
      const where = spaces.length > 1 ? `ti chiedo in quale spazio metterla (${names(spaces)})` : `la aggiungo in ${names(spaces)}`;
      return reply(message, `Scrivimi una task e ${where}.\n\nLa prima riga è il titolo, le altre la descrizione. Quando è salvata metto 👍 al tuo messaggio.`);
    }
    if (spaces.length === 1) return save(message, spaces[0].id);
    // The question answers the message, so the choice brings the message back with it: there is nothing to remember
    // here, and a button works after a restart too.
    const buttons = spaces.map((s) => ({ text: s.name, callback_data: s.id }));
    const inline_keyboard = [];
    while (buttons.length) inline_keyboard.push(buttons.splice(0, 2));
    await insist(() => send(message, "In quale spazio?", { reply_markup: { inline_keyboard } })); // unasked, it would be lost
  });
}

const answered = new Set(); // questions whose task is made: a second tap may already be on its way

/** A space was chosen, under a question of onMessage. */
async function onChoice({ id, from, message: question, data }) {
  if (!isOwner(from, question?.chat)) return log("ignorata una scelta che non è del proprietario");
  await telegram("answerCallbackQuery", { callback_query_id: id }).catch(() => {}); // too old to answer: no matter
  if (answered.has(question.message_id)) return;
  const message = question.reply_to_message;
  if (!message?.text) return reply(question, "Non trovo più il messaggio di questa task: scrivimela di nuovo.");
  await orTell(message, async () => {
    await save(message, data);
    answered.add(question.message_id);
    const name = question.reply_markup?.inline_keyboard.flat().find((b) => b.callback_data === data)?.text;
    await telegram("editMessageText", { chat_id: question.chat.id, message_id: question.message_id, text: `Salvata in «${name}»` })
      .catch((e) => log("domanda non aggiornata:", e.message));
  });
}

async function main() {
  if (!TOKEN) throw new SetupError("Manca TELEGRAM_TOKEN");
  if (!/^\d+$/.test(OWNER)) throw new SetupError("TELEGRAM_OWNER_ID deve essere il tuo ID numerico (solo cifre)");
  if (!KEY.startsWith("pallino_")) throw new SetupError("PALLINO_KEY deve essere una chiave API di Pallino (pallino_…)");

  let spaces;
  try {
    spaces = await findSpaces();
  } catch (e) {
    if (e instanceof Refused && !e.again) throw new SetupError(e.message);
    throw e;
  }
  const me = await insist(() => telegram("getMe"));
  log(`@${me.username} è pronto: le task vanno in ${names(spaces)}`);

  // One update at a time: asking for the next one tells Telegram that the one before is done. A message or a
  // choice is forgotten only once it is dealt with, so a restart loses nothing.
  let offset;
  const next = (timeout) => ({ offset, timeout, limit: 1, allowed_updates: ["message", "callback_query"] });
  while (!stop.signal.aborted) {
    let updates;
    try {
      updates = await insist(() => telegram("getUpdates", next(POLL_SECONDS), { seconds: POLL_SECONDS + 15, stoppable: true }));
    } catch (e) {
      if (stop.signal.aborted) break;
      throw e;
    }
    for (const update of updates) {
      if (update.message) await onMessage(update.message);
      if (update.callback_query) await onChoice(update.callback_query);
      offset = update.update_id + 1;
    }
  }
  if (offset) await telegram("getUpdates", next(0), { seconds: 5 }).catch(() => {});
}

try {
  await main();
} catch (e) {
  if (!stop.signal.aborted) {
    log(e instanceof SetupError || e instanceof Refused ? e.message : e);
    process.exitCode = 1;
  }
}
log("fermo");
