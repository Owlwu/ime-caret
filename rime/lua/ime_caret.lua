-- Publish the current Rime mode. Key events are left untouched.
local M = {}

local function publish(env, ctx)
    if not env.state_path then
        return
    end

    local line = ctx:get_option("ascii_mode") and "ascii=1\n" or "ascii=0\n"
    local path = env.state_path
    -- rename() replaces an existing file on macOS. On Windows the reader
    -- validates the complete record and retries an interrupted write.
    local target = env.atomic_replace and (path .. ".tmp") or path
    local file = io.open(target, "wb")
    if not file then
        return
    end
    local written = file:write(line)
    local closed = file:close()
    if env.atomic_replace and not (written and closed and os.rename(target, path)) then
        os.remove(target)
    end
end

function M.init(env)
    local dir = rime_api.get_user_data_dir()
    if dir and dir ~= "" then
        env.state_path = dir .. "/ime-caret.state"
        env.atomic_replace = package.config:sub(1, 1) == "/"
    end
    env.option_connection = env.engine.context.option_update_notifier:connect(function(ctx, option)
        if option == "ascii_mode" then
            publish(env, ctx)
        end
    end)
end

function M.func(key, env)
    if not key:release() then
        publish(env, env.engine.context)
    end
    return 2 -- kNoop
end

function M.fini(env)
    if env.option_connection then
        env.option_connection:disconnect()
    end
end

return M
