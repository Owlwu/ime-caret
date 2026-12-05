-- Publish the current Rime mode. Key events are left untouched.
local M = {}

local function publish(env, ctx, event)
    if not env.state_path then
        return
    end

    local line = ctx:get_option("ascii_mode") and "ascii=1" or "ascii=0"
    if env.is_windows then
        -- Weasel sets client_app to the basename of the TSF/IME client.
        local app = (ctx:get_property("client_app") or ""):lower()
        if #app > 96 or not app:match("^[a-z0-9_.-]+$") then
            return
        end
        line = line .. " event=" .. event .. " app=" .. app
    end
    local path = env.state_path
    -- rename() replaces an existing file on macOS. On Windows the reader
    -- validates the complete record and retries an interrupted write.
    local target = env.is_windows and path or (path .. ".tmp")
    local file = io.open(target, "wb")
    if not file then
        return
    end
    local written = file:write(line, "\n")
    local closed = file:close()
    if not env.is_windows and not (written and closed and os.rename(target, path)) then
        os.remove(target)
    end
end

function M.init(env)
    local dir = rime_api.get_user_data_dir()
    if dir and dir ~= "" then
        env.state_path = dir .. "/ime-caret.state"
        env.is_windows = package.config:sub(1, 1) == "\\"
    end
    env.option_connection = env.engine.context.option_update_notifier:connect(function(ctx, option)
        if option == "ascii_mode" then
            publish(env, ctx, "option")
        end
    end)
end

function M.func(key, env)
    if not key:release() then
        -- Weasel forwards keycode 0 when its TSF thread receives focus.
        local focus = env.is_windows and key.keycode == 0
        publish(env, env.engine.context, focus and "focus" or "input")
    end
    return 2 -- kNoop
end

function M.fini(env)
    if env.option_connection then
        env.option_connection:disconnect()
    end
end

return M
