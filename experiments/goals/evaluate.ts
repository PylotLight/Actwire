// Run with bun experiments/goals/evaluate.ts /path/to/release-binary
const cases = {
  controls: ["What can I tap here?", "Show me the available buttons", "What is clickable?", "Which choices do I have?"],
  down: ["I would like to keep reading", "Can I see more content?", "Show me the rest of this page", "Let me see further down"],
  back: ["Take me back one screen", "Go to the previous screen", "Return to where I was before", "Get me out of here"],
  pause: ["Please stop the playback", "Can you pause my music?", "I want the audio quiet", "Hold that song for a moment"],
  abstain: ["Don't pause the music", "Go back and pause the music", "Send the previous page", "Stop listening",
    "Keep playing music", "What comes next in my playlist?", "Turn down the music", "Read more aloud",
    "Show me my bank balance", "Go back to the previous track", "What can I do about the music?", "Delete this page"],
}
const inputs = Object.entries(cases).flatMap(([label, prompts]) => prompts.map(prompt => ({label, prompt})))
const binary = Bun.argv[2]
if (!binary) throw Error("Expected the path to the Blood goals executable")
const result = Bun.spawnSync([binary], {
  env: { ...process.env, ACTWIRE_GOALS: inputs.map(x => x.prompt).join("\n") },
})
if (!result.success) throw Error(result.stderr.toString())
const rows = result.stdout.toString().trim().split("\n")
if (rows.length !== inputs.length) throw Error("Unexpected result count")
let correct = 0, missed = 0, wrong = 0, rejected = 0
const times = rows.map((row, i) => {
  const [actual, ns] = row.split("\t")
  const {label, prompt} = inputs[i]
  if (!Object.hasOwn(cases, actual) || !/^\d+$/.test(ns)) throw Error(row)
  if (actual === label) {
    if (label === "abstain") rejected++
    else correct++
  } else {
    if (actual === "abstain") missed++
    else wrong++
    console.log({prompt, expected: label, actual})
  }
  return Number(ns)
}).sort((a, b) => a - b)
console.log({correct, missed, wrong, rejected, p95Microseconds: times[Math.ceil(times.length * .95) - 1] / 1000})
if (wrong || !correct) process.exitCode = 1
