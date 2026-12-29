// The bot, from outside: the real program, between a Telegram and a Pallino that live in this file.
//   node --test telegram-bot/bot.test.mjs
import assert from "node:assert/strict";
import { spawn } from "node:child_process";
import { once } from "node:events";
import { createServer } from "node:http";
import { after, test } from "node:test";
import { fileURLToPath } from "node:url";

const BOT = fileURLToPath(new URL("bot.mjs", import.meta.url));
const OWNER = 1001;
const CHAT = { id: OWNER, type: "private" };
const PERSONAL = { id: "space-1", name: "Personal", actions: { task: ["create"] } };

const running = new Set();
after(() => running.forEach((close) => close()));

async function serve(answer) {
  const server = createServer(async (req, res) => {
    let text = "";
    for await (const chunk of req) text += chunk;
    const [status, body] = await answer(req, text && JSON.parse(text));
    res.writeHead(status, { "Content-Type": "application/json" }).end(JSON.stringify(body));
  });
  await once(server.listen(0, "127.0.0.1"), "listening");
  return { server, url: `http://127.0.0.1:${server.address().port}` };
}

const WORK = { id: "space-2", name: "Work", actions: { task: ["read", "create"] } };
const READ_ONLY = { id: "space-3", name: "Read", actions: { task: ["read"] } };

/**
 * Starts the bot. `messages` wait for it at Telegram, `spaces` are those of its key, `refusals` are the answers of
 * Pallino to the first tasks. `tasks`, `replies`, `reactions`, `questions` (with buttons) and `edits` collect what the
 * bot does; `pending` is what Telegram would still deliver to it, and `tap` presses a button of a question.
 */
async function start({ messages = [], spaces = [PERSONAL], refusals = [], env = {} } = {}) {
  const bot = { tasks: [], replies: [], reactions: [], questions: [], edits: [], log: "" };
  bot.pending = messages.map((message, i) => ({
    update_id: 50 + i,
    message: { message_id: i + 1, from: { id: OWNER }, chat: CHAT, ...message },
  }));
  bot.tap = (question, name, from = { id: OWNER }) => {
    const { reply_markup, reply_parameters } = bot.questions[question];
    const data = reply_markup.inline_keyboard.flat().find((b) => b.text === name).callback_data;
    const reply_to_message = { message_id: reply_parameters.message_id, chat: CHAT, ...messages[reply_parameters.message_id - 1] };
    const message = { message_id: 900 + question, chat: CHAT, reply_markup, reply_to_message };
    bot.pending.push({ update_id: 70 + bot.taps++, callback_query: { id: "tap", from, data, message } });
  };
  bot.taps = 0;

  const telegram = await serve(async (req, params) => {
    const method = req.url.split("/").pop();
    if (method === "getMe") return [200, { ok: true, result: { username: "example_bot" } }];
    if (method === "getUpdates") {
      bot.pending = bot.pending.filter((u) => u.update_id >= (params.offset ?? 0));
      if (!bot.pending.length && params.timeout) await new Promise((done) => setTimeout(done, 20));
      return [200, { ok: true, result: bot.pending.slice(0, params.limit) }];
    }
    if (method === "sendMessage") params.reply_markup ? bot.questions.push(params) : bot.replies.push(params.text);
    if (method === "editMessageText") bot.edits.push(params.text);
    if (method === "setMessageReaction") bot.reactions.push(params.message_id);
    return [200, { ok: true, result: true }];
  });
  const pallino = await serve((req, body) => {
    assert.equal(req.headers.authorization, "Bearer pallino_test");
    if (req.method === "GET") return [200, { spaces }];
    const refusal = refusals.shift();
    if (refusal) return refusal;
    bot.tasks.push({ path: req.url, ...body });
    return [201, { id: "task" }];
  });

  const child = spawn(process.execPath, [BOT], {
    env: {
      TELEGRAM_API: telegram.url, PALLINO_URL: pallino.url,
      TELEGRAM_TOKEN: "1:test", TELEGRAM_OWNER_ID: String(OWNER), PALLINO_KEY: "pallino_test", ...env,
    },
  });
  for (const stream of [child.stdout, child.stderr]) stream.setEncoding("utf8").on("data", (text) => (bot.log += text));
  const exited = once(child, "close").then(([code]) => (bot.code = code));
  const close = () => {
    child.kill("SIGKILL");
    for (const { server } of [telegram, pallino]) server.close().closeAllConnections();
    running.delete(close);
  };
  running.add(close);

  bot.until = async (ready) => {
    const end = Date.now() + 15_000;
    while (!ready()) {
      if (Date.now() > end) assert.fail(`the bot didn't get there:\n${bot.log}`);
      await new Promise((done) => setTimeout(done, 10));
    }
  };
  bot.exit = async () => { await exited; close(); return bot.code; };
  bot.stop = () => { child.kill("SIGTERM"); return bot.exit(); };
  return bot;
}

test("the first line is the title, the others the description, and 👍 says it is saved", async () => {
  const bot = await start({ messages: [{ text: "  Buy milk \r\n\r\ntwo litres\nnot skimmed " }, { text: "Call Anna" }] });
  await bot.until(() => bot.reactions.length === 2);
  assert.deepEqual(bot.tasks, [
    { path: "/v1/agent/spaces/space-1/tasks", title: "Buy milk", desc: "two litres\nnot skimmed" },
    { path: "/v1/agent/spaces/space-1/tasks", title: "Call Anna", desc: "" },
  ]);
  assert.deepEqual(bot.reactions, [1, 2]);
  assert.equal(await bot.stop(), 0);
  assert.deepEqual(bot.pending, [], "Telegram would deliver them again at the next start");
});

test("a first line too long for a title is cut there and kept whole in the description", async () => {
  const text = "🙂".repeat(501);
  const bot = await start({ messages: [{ text }] });
  await bot.until(() => bot.tasks.length);
  assert.equal([...bot.tasks[0].title].length, 500);
  assert.equal(bot.tasks[0].desc, text);
});

test("strangers and groups get neither a task nor an answer", async () => {
  const bot = await start({
    messages: [
      { text: "stranger", from: { id: 2002 }, chat: { id: 2002, type: "private" } },
      { text: "group", chat: { id: -5, type: "group" } },
      { text: "mine" },
    ],
  });
  await bot.until(() => bot.reactions.length);
  assert.deepEqual(bot.tasks.map((t) => t.title), ["mine"]);
  assert.deepEqual(bot.replies, []);
});

test("/start explains, and a message without text says that no task was made", async () => {
  const bot = await start({ messages: [{ text: "/start" }, { photo: [] }] });
  await bot.until(() => bot.replies.length === 2);
  assert.match(bot.replies[0], /Personal/);
  assert.match(bot.replies[1], /non ho creato/);
  assert.deepEqual(bot.tasks, []);
});

test("while Pallino is down the bot tries again, and saves the task once", async () => {
  const bot = await start({ messages: [{ text: "later" }], refusals: [[503, null]] });
  await bot.until(() => bot.reactions.length);
  assert.equal(bot.tasks.length, 1);
  assert.deepEqual(bot.replies, []);
});

test("a message whose task isn't saved yet stays with Telegram when the bot stops", async () => {
  const bot = await start({ messages: [{ text: "later" }], refusals: Array(9).fill([503, null]) });
  await bot.until(() => bot.log.includes("Pallino 503"));
  assert.equal(await bot.stop(), 0);
  assert.equal(bot.pending.length, 1);
});

test("a refusal that won't pass is told, and the next message goes on", async () => {
  const bot = await start({
    messages: [{ text: "no" }, { text: "yes" }],
    refusals: [[401, { error: { code: "unauthorized" } }]],
  });
  await bot.until(() => bot.reactions.length);
  assert.match(bot.replies[0], /Task non creata.*chiave API/);
  assert.deepEqual(bot.tasks.map((t) => t.title), ["yes"]);
});

test("with a key for more spaces, the bot asks where, and makes the task once one is chosen", async () => {
  const bot = await start({ spaces: [PERSONAL, WORK, READ_ONLY], messages: [{ text: "report\nby Friday" }] });
  await bot.until(() => bot.questions.length);
  assert.deepEqual(bot.questions[0].reply_markup.inline_keyboard.flat().map((b) => b.text), ["Personal", "Work"]);
  assert.deepEqual(bot.tasks, [], "nothing is made before the choice");

  bot.tap(0, "Work", { id: 2002 });
  bot.tap(0, "Work");
  bot.tap(0, "Personal"); // a second tap, before the buttons go
  await bot.until(() => bot.edits.length && !bot.pending.length);
  assert.deepEqual(bot.tasks, [{ path: "/v1/agent/spaces/space-2/tasks", title: "report", desc: "by Friday" }]);
  assert.deepEqual(bot.edits, ["Salvata in «Work»"]);
  assert.deepEqual(bot.reactions, [1]);
});

test("a choice that is refused can be made again", async () => {
  const bot = await start({ spaces: [PERSONAL, WORK], messages: [{ text: "report" }], refusals: [[403, { error: { code: "forbidden" } }]] });
  await bot.until(() => bot.questions.length);
  bot.tap(0, "Work");
  await bot.until(() => bot.replies.length);
  assert.match(bot.replies[0], /Task non creata.*forbidden/);
  bot.tap(0, "Personal");
  await bot.until(() => bot.edits.length);
  assert.deepEqual(bot.tasks.map((t) => t.path), ["/v1/agent/spaces/space-1/tasks"]);
});

test("PALLINO_SPACE sends every task to one space, without asking", async () => {
  const spaces = [PERSONAL, WORK, READ_ONLY];
  const bot = await start({ spaces, env: { PALLINO_SPACE: "work" }, messages: [{ text: "report" }] });
  await bot.until(() => bot.reactions.length);
  assert.equal(bot.tasks[0].path, "/v1/agent/spaces/space-2/tasks");
  assert.deepEqual(bot.questions, []);

  const lost = await start({ spaces, env: { PALLINO_SPACE: "Read" } });
  assert.equal(await lost.exit(), 1);
  assert.match(lost.log, /PALLINO_SPACE.*«Personal», «Work»/);
});

test("a wrong setting stops the bot and says which, without the secrets", async () => {
  for (const [env, reason] of [
    [{ TELEGRAM_TOKEN: "" }, /TELEGRAM_TOKEN/],
    [{ TELEGRAM_OWNER_ID: "@me" }, /TELEGRAM_OWNER_ID/],
    [{ PALLINO_KEY: "secret-of-something-else" }, /PALLINO_KEY/],
  ]) {
    const bot = await start({ env });
    assert.equal(await bot.exit(), 1);
    assert.match(bot.log, reason);
    assert.doesNotMatch(bot.log, /1:test|secret-of/);
  }
});
