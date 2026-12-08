import { Bot, UserRound } from "lucide-react";

const providerLabels = {
  gemini: "Gemini",
  openrouter: "OpenRouter",
  openai: "OpenAI",
  deterministic: "NexTender rules",
};

export default function ChatMessage({ message }) {
  const isUser = message.role === "user";
  const text = message.message || message.content || "";
  const provider = String(message.provider || "").toLowerCase();
  const providerLabel = providerLabels[provider];
  const sourceLabel = !isUser && message.fallbackUsed
    ? (providerLabel ? `Fallback · ${providerLabel}` : "Fallback response")
    : !isUser && providerLabel
      ? providerLabel
      : "";

  return (
    <div className={`chat-message ${isUser ? "chat-message--user" : "chat-message--ai"}`}>
      <span className="chat-message__avatar" aria-hidden="true">
        {isUser ? <UserRound size={16} /> : <Bot size={16} />}
      </span>
      <div>
        <small>{isUser ? "You" : "NexTender AI"}</small>
        {sourceLabel && <small className="chat-message__source">{sourceLabel}</small>}
        <p>{text}</p>
      </div>
    </div>
  );
}
