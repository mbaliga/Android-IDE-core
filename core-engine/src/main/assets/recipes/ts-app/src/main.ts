import { greet } from "./greet.js";

const target = document.getElementById("out");
if (target) target.textContent = greet("Fonebrew");
