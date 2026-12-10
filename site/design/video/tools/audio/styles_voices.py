"""Role -> candidate voices and delivery styles (style text goes to speech_metadata, never into the spoken text)."""
STYLE={
"boss":"Deep, slow, calm, bored comic menace, a Kerala boss swagger, a chuckle in the throat, never shouting, short heavy pauses, slightly gravelly, speaks Malayalam like a local Kerala man",
"rival":"Young nervous Kerala man, quick, higher pitched, voice rising and a little shaky, desperate to impress, colloquial Malayalam",
"amma":"A Kerala mother calling from the kitchen, loud, warm, slightly annoyed, bossy and affectionate, colloquial Malayalam, speaking from a distance with energy",
"achan":"A Kerala father, dry, deadpan, slow, grumbling, squinting at something, colloquial Malayalam, low energy, wry",
"you":"A lazy young Kerala man on a sofa, a bit defensive, casual, low energy, colloquial Malayalam, mumbling slightly",
"founder":"A young Indian developer from Kerala talking to his phone camera, casual, relaxed, a little dry, like a voice note to a friend, natural contractions, small hesitations, not an announcer, not salesy",
}
CAND={
"boss":["Charon","Fenrir","Algenib"],
"rival":["Puck","Sadachbia","Orus"],
"amma":["Gacrux","Vindemiatrix","Sulafat"],
"achan":["Iapetus","Rasalgethi","Umbriel"],
"you":["Achird","Zephyr","Sadaltager"],
"founder":["Achird","Puck","Sadaltager"],
}
# pilot lines per role: (style video, line id)
PILOT={"boss":[("01-sheru-boss","L05"),("01-sheru-boss","L04")],"rival":[("01-sheru-boss","L02"),("01-sheru-boss","L03")],
"amma":[("03-family-skit","L01"),("03-family-skit","L04")],"achan":[("03-family-skit","L03"),("03-family-skit","L12")],
"you":[("03-family-skit","L02"),("03-family-skit","L05")],"founder":[("04-founder-reply","L01"),("04-founder-reply","L06")]}
