package io.github.oussamasghaer.labs.l16;

import java.util.ArrayList;
import java.util.List;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;

/**
 * A stand-in for the LLM in the checks: no network, fully scripted. On every call it records the prompt and the
 * tools it was offered, calls the tool "findTransactions" once with the arguments the current test scripted (as a
 * real model would after reading the question), and answers with a fixed sentence. Not part of your solution.
 */
class ScriptedChatModel implements ChatModel {

    final List<Prompt> prompts = new ArrayList<>();
    final List<ToolCallback> lastTools = new ArrayList<>();
    String toolArguments = "{}";
    String lastToolResult;

    void reset(String arguments) {
        prompts.clear();
        lastTools.clear();
        toolArguments = arguments;
        lastToolResult = null;
    }

    @Override
    public ChatResponse call(Prompt prompt) {
        prompts.add(prompt);
        lastTools.clear();
        if (prompt.getOptions() instanceof ToolCallingChatOptions options && options.getToolCallbacks() != null) {
            lastTools.addAll(options.getToolCallbacks());
        }
        lastTools.stream().filter(t -> t.getToolDefinition().name().equals("findTransactions")).findFirst()
                .ifPresent(tool -> lastToolResult = tool.call(toolArguments));
        String answer = lastToolResult == null ? "I could not search." : "Here are the matching transactions.";
        return new ChatResponse(List.of(new Generation(new AssistantMessage(answer))));
    }

    @Override
    public ChatOptions getOptions() {
        return ToolCallingChatOptions.builder().build();
    }
}
