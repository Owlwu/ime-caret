local path = assert(arg[1], "pass a writable test directory") .. "/ime-caret.state"
local callback
local disconnected
local ascii = false
local context = {}
function context:get_option(name)
    assert(name == "ascii_mode")
    return ascii
end

function context:get_property(name)
    assert(name == "client_app")
    return "Idea64.exe"
end

context.option_update_notifier = {
    connect = function(_, handler)
        callback = handler
        return {disconnect = function() disconnected = true end}
    end,
}

rime_api = {get_user_data_dir = function() return arg[1] end}
local config = package.config
local focus = {keycode = 0, release = function() return false end}
local pressed = {keycode = 65, release = function() return false end}
local released = {release = function() return true end}
local function assert_state(expected)
    local file = assert(io.open(path, "rb"))
    assert(file:read("*a") == expected)
    file:close()
end

for _, separator in ipairs({"/", "\\"}) do
    package.config = separator .. config:sub(2)
    os.remove(path)
    disconnected = false
    local reporter = dofile("rime/lua/ime_caret.lua")
    local env = {engine = {context = context}}
    reporter.init(env)
    assert(not io.open(path, "rb"), "initialization should not publish an inactive session")
    local windows = separator == "\\"
    local function expected(ascii, event)
        return "ascii=" .. ascii .. (windows and (" event=" .. event .. " app=idea64.exe") or "") .. "\n"
    end
    ascii = false
    assert(reporter.func(focus, env) == 2)
    assert_state(expected("0", "focus"))
    assert(reporter.func(pressed, env) == 2)
    assert_state(expected("0", "input"))
    ascii = true
    assert(reporter.func(released, env) == 2)
    assert_state(expected("0", "input"))
    callback(context, "another_option")
    assert_state(expected("0", "input"))
    callback(context, "ascii_mode")
    assert_state(expected("1", "option"))
    reporter.fini(env)
    assert(disconnected)
end
os.remove(path)
