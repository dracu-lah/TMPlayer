// Settings' "Chats tab" choice, beside the PIN. Settings has no gate on the web, so while the tab
// asks for the PIN, changing that asks it too.
import { t } from '../i18n'
import { form } from '../form'
import { setSetting } from '../store'
import { rowDomId } from '../screens/SettingsFind'
import { CHATS_TAB_KEY, STORED, type ChatsTab } from './chatsTab'
import { chatsMode } from './chatsMode'
import { askChatsPin, setPinForChats } from './Profiles'
import { Choices, TvPanel } from './SettingsParts'

const CHOICES: ChatsTab[] = ['shown', 'pin', 'hidden']
const label = (v: ChatsTab) => t(`lock.chats_tab_${v}`)
const DETAIL = {
    shown: 'lock.chats_tab_shown_detail',
    pin: 'lock.chats_tab_pin_detail_web',
    hidden: 'lock.chats_tab_hidden_detail',
} as const

export function ChatsTabRow() {
    let box!: HTMLDivElement
    let busy = false
    const pick = async (next: ChatsTab) => {
        // The choice moves only once the change is made: a cancelled pad leaves it where it was.
        const was = CHOICES.indexOf(chatsMode())
        box.querySelectorAll('input')[was].checked = true
        if (busy || next === chatsMode()) return
        busy = true
        try {
            if (chatsMode() === 'pin' && !(await askChatsPin())) return
            if (next === 'pin' && !(await setPinForChats())) return
            setSetting(CHATS_TAB_KEY, STORED[next])
        } finally {
            busy = false
        }
    }
    const body = () => (
        <div ref={box}>
            <Choices label="chats-tab-label" name="chats-tab" options={CHOICES.map((value) => ({ value, label: label(value) }))} value={chatsMode()} onPick={(v) => void pick(v)} />
            <p class="muted small">{t(DETAIL[chatsMode()])}</p>
        </div>
    )
    return form() === 'tv' ? (
        <TvPanel title={t('lock.chats_tab')} id="chats-tab-label" anchor={rowDomId(CHATS_TAB_KEY)}>
            {body()}
        </TvPanel>
    ) : (
        <div class="set-card">
            <div class="set-block" id={rowDomId(CHATS_TAB_KEY)}>
                <h3 class="set-block-title" id="chats-tab-label">{t('lock.chats_tab')}</h3>
                {body()}
            </div>
        </div>
    )
}
