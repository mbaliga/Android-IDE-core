import { greet } from "./greet.js";

function check(actual: string, expected: string): void {
  if (actual !== expected) throw new Error(`expected ${JSON.stringify(expected)}, got ${JSON.stringify(actual)}`);
}

check(greet("world"), "Hello, world!");
check(greet(""), "Hello, !");
console.log("ok - greet");
