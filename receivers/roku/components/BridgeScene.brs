sub init()
    m.player = m.top.findNode("player")
    m.picture = m.top.findNode("picture")
    m.timer = m.top.findNode("refresh")
    m.timer.observeField("fire", "showFrame")
    m.counter = 0
    prompt()
end sub

sub prompt()
    m.keyboard = CreateObject("roSGNode", "KeyboardDialog")
    m.keyboard.title = "CastBridge - URL completa"
    m.keyboard.text = "http://"
    m.keyboard.buttons = ["Video MP4", "Foto", "Pantalla", "Pantalla + audio"]
    m.keyboard.observeField("buttonSelected", "playSelection")
    m.top.dialog = m.keyboard
end sub

sub playSelection()
    m.url = m.keyboard.text + "/media"
    mode = m.keyboard.buttonSelected
    m.keyboard.close = true
    if mode = 0 or mode = 3 then
        item = CreateObject("roSGNode", "ContentNode")
        item.url = m.url
        if mode = 3 then
            item.url = m.keyboard.text + "/live.m3u8"
            item.streamFormat = "hls"
            item.live = true
        else
            item.streamFormat = "mp4"
        end if
        m.player.content = item
        m.player.visible = true
        m.player.setFocus(true)
        m.player.control = "play"
    else
        m.top.setFocus(true)
        showFrame()
        if mode = 2 then m.timer.control = "start"
    end if
end sub

sub showFrame()
    if m.picture.loadStatus = "loading" then return
    m.counter = m.counter + 1
    m.picture.uri = m.url + "?t=" + m.counter.toStr()
end sub

function onKeyEvent(key as string, press as boolean) as boolean
    if press and key = "back" and m.top.dialog = invalid then
        m.timer.control = "stop"
        m.player.control = "stop"
        m.player.visible = false
        m.picture.uri = ""
        prompt()
        return true
    end if
    return false
end function
