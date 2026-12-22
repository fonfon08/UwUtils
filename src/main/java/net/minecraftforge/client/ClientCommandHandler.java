package net.minecraftforge.client;

import java.util.HashMap;
import java.util.Map;

import net.minecraft.command.ICommand;
import net.minecraft.command.ICommandSender;

/**
 * Stub command router. Stores registered client commands and dispatches them
 * the way the real handler does: return 1 on execution, 0 when no command
 * matched, so caller comparisons like {@code != 0} keep working.
 */
public class ClientCommandHandler {
    public static final ClientCommandHandler instance = new ClientCommandHandler();
    public String[] latestAutoComplete = null;

    private final Map<String, ICommand> commands = new HashMap<String, ICommand>();

    public ClientCommandHandler() {
    }

    public ICommand registerCommand(ICommand command) {
        commands.put(command.getCommandName(), command);
        return command;
    }

    public int executeCommand(ICommandSender sender, String message) {
        String body = message != null && message.startsWith("/")
                ? message.substring(1) : message;
        if (body == null || body.isEmpty()) {
            return 0;
        }
        String[] parts = body.split(" ");
        ICommand command = commands.get(parts[0]);
        if (command == null) {
            return 0;
        }
        try {
            String[] args = new String[parts.length - 1];
            System.arraycopy(parts, 1, args, 0, args.length);
            command.processCommand(sender, args);
            return 1;
        } catch (Throwable throwable) {
            System.err.println("[uwutils] client command failed: " + parts[0]
                    + " : " + throwable);
            return 0;
        }
    }

    public void autoComplete(String leftOfCursor, String full) {
        // Real handler fills latestAutoComplete; no caller here reads it.
    }
}
