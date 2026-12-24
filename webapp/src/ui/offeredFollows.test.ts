// Another device's whole folders, taken at the chat question (EG2-2).
import test from 'node:test'
import assert from 'node:assert/strict'
import { withOffered } from './follows.ts'

const now = [{ id: 3, title: 'Trips' }, { id: 6, title: 'Work' }]

test('only a folder with the same number and name is followed, with what was left out', () => {
    const offered = [{ id: 3, name: 'Trips', out: [4, 9] }, { id: 5, name: 'Gone', out: [] }, { id: 6, name: 'Cooking', out: [] }]
    assert.equal(withOffered('', 7, offered, now), '3\t7\t4,9\tTrips')
})

test('a chat left out here already stays left out', () => {
    assert.equal(withOffered('3\t7\t2\tTrips', 7, [{ id: 3, name: 'Trips', out: [4] }], now), '3\t7\t4,2\tTrips')
})
