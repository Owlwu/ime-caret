--[[
  ime_state.lua —— 小狼毫中英文状态上报
  ------------------------------------------------------------
  写出当前 ascii_mode 到 %TEMP%\rime_ime_state.txt

  只使用 option_update_notifier：
    这是 Rime 官方状态变更回调，仅在 ascii_mode 真正切换后触发，
    读到的必然是切换后的新值，可做到"按键即刻生效"。

  已知限制（无法在此层解决）：
    小狼毫按窗口分别记住中英状态。IDE 为英文、其他窗口为中文时，
    切回 IDE 不会产生 ascii_mode 变更事件，文件会保留别的窗口的值。
    Rime lua 未提供窗口焦点回调（focus_in/focus_out 均不存在），
    因此该场景只能靠按一次键来校正。

  安全性：只读状态 + 写独立临时文件，不影响输入。
--]]

local M = {}

local last_written = nil

local function state_path()
    local dir = os.getenv("TEMP")
    if dir == nil or dir == "" then
        dir = os.getenv("TMP")
    end
    if dir == nil or dir == "" then
        dir = "C:\\Windows\\Temp"
    end
    return dir .. "\\rime_ime_state.txt"
end

local function write_state(ascii, source)
    local line = "ascii=" .. (ascii and "1" or "0") ..
            " source=" .. tostring(source)
    if line == last_written then
        return
    end
    local f = io.open(state_path(), "wb")
    if not f then
        return
    end
    pcall(function()
        f:write(line .. "\n")
    end)
    f:close()
    last_written = line
end

local function read_ascii(env)
    local ctx = env and env.engine and env.engine.context
    if ctx == nil then
        return nil
    end
    local ok, val = pcall(function()
        return ctx:get_option("ascii_mode")
    end)
    if ok then
        return val and true or false
    end
    return nil
end

function M.init(env)
    local a = read_ascii(env)
    if a == nil then
        a = true
    end
    last_written = nil
    write_state(a, "init")

    pcall(function()
        env.option_conn = env.engine.context.option_update_notifier:connect(
            function(ctx, option_name)
                if option_name == "ascii_mode" then
                    local v = false
                    pcall(function()
                        v = ctx:get_option("ascii_mode") and true or false
                    end)
                    last_written = nil
                    write_state(v, "option")
                end
            end)
    end)

    local df = io.open(state_path() .. ".diag", "wb")
    if df then
        df:write("init_ok\n")
        df:write("option_conn=" .. (env.option_conn and "1" or "0") .. "\n")
        df:close()
    end
end

function M.fini(env)
    if env and env.option_conn then
        pcall(function() env.option_conn:disconnect() end)
        env.option_conn = nil
    end
end

--[[
  func 兼容 filter 与 processor 两种调用约定。
    作为 filter：input 支持 :iter()，需透传候选流
    作为 processor：key 无 :iter()，返回 kNoop(2) 放行
--]]
function M.func(a, b)
    local env = b
    local is_iterable = false
    if a ~= nil then
        local ok, it = pcall(function() return a.iter end)
        if ok and it ~= nil then
            is_iterable = true
        end
    end

    local ascii = read_ascii(env)
    if ascii ~= nil then
        write_state(ascii, is_iterable and "filter" or "processor")
    end

    if is_iterable then
        for cand in a:iter() do
            yield(cand)
        end
        return
    end
    return 2
end

return M
