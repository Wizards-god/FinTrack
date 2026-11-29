// The verses shown at the foot of every page (ui/verse.js picks which one).
//
// Each verse is a short passage from Indian scripture, with:
//   id          a stable name, used to remember which verses you have already seen
//   source      where it comes from, in words a person would say ("Bhagavad Gita 2.47")
//   sanskrit    the text in Devanagari, one line of the verse per "\n", with the danda marks as printed
//   translation the meaning in English, written for FinTrack in its own words (not copied from a published translation)
//   lesson      one plain sentence on what it can mean for how you live or handle money
//
// Where the text comes from. The Sanskrit was copied from the pages named in the comment above each
// entry, not typed from memory, and then compared again with those pages and others. Two notes on that:
//   - Editions differ in spelling, word spacing and verse numbers. The text follows the page named; where
//     editions disagree on the number, or a saying is only traditionally credited, the source says so
//     (for example "Hitopadesha" alone, or "also in the Mahabharata").
//   - The sources print the verse number inside the final danda ("॥२.४७॥"). That number is left out here
//     because the source line already says it.
//
// To add a verse: copy its text from a reliable page, add the entry below with that page's address in a
// comment, and keep the translation and lesson in plain, unpreachy words with no exclamation marks.

export const VERSES = [
  // ---------------------------------------------------------------------------
  // Bhagavad Gita
  // ---------------------------------------------------------------------------

  // https://heritage.iitk.ac.in/gitasupersite/srimad?language=dv&field_chapter_value=2&field_nsutra_value=14
  {
    id: 'gita-2-14',
    source: 'Bhagavad Gita 2.14',
    sanskrit: 'मात्रास्पर्शास्तु कौन्तेय शीतोष्णसुखदुःखदाः ।\nआगमापायिनोऽनित्यास्तांस्तितिक्षस्व भारत ॥',
    translation: 'Contact with the world brings heat and cold, pleasure and pain. Each one arrives, then leaves, and none of it lasts, so learn to bear it.',
    lesson: 'Good months and bad months both pass, so a rough stretch is not the whole story and a lucky one is not a plan.',
  },

  // https://heritage.iitk.ac.in/gitasupersite/srimad?language=dv&field_chapter_value=2&field_nsutra_value=38
  {
    id: 'gita-2-38',
    source: 'Bhagavad Gita 2.38',
    sanskrit: 'सुखदुःखे समे कृत्वा लाभालाभौ जयाजयौ ।\nततो युद्धाय युज्यस्व नैवं पापमवाप्स्यसि ॥',
    translation: 'Treat pleasure and pain, gain and loss, winning and losing as the same, and then prepare for the battle. That way no sin will cling to you.',
    lesson: 'The verse speaks of battle, but the evenness it asks for fits money too: a loss should not shake you and a windfall should not go to your head.',
  },

  // https://heritage.iitk.ac.in/gitasupersite/srimad?language=dv&field_chapter_value=2&field_nsutra_value=40
  {
    id: 'gita-2-40',
    source: 'Bhagavad Gita 2.40',
    sanskrit: 'नेहाभिक्रमनाशोऽस्ति प्रत्यवायो न विद्यते ।\nस्वल्पमप्यस्य धर्मस्य त्रायते महतो भयात् ॥',
    translation: 'On this path no effort is ever lost, and nothing you do turns against you. Even a little of it protects you from great fear.',
    lesson: 'A savings habit you paused is not wasted, because what you put aside before the pause still counts, so pick it up again rather than starting over.',
  },

  // https://heritage.iitk.ac.in/gitasupersite/srimad?language=dv&field_chapter_value=2&field_nsutra_value=47
  {
    id: 'gita-2-47',
    source: 'Bhagavad Gita 2.47',
    sanskrit: 'कर्मण्येवाधिकारस्ते मा फलेषु कदाचन ।\nमा कर्मफलहेतुर्भूर्मा ते सङ्गोऽस्त्वकर्मणि ॥',
    translation: 'Your claim is on the work itself, never on what it brings. Do not make the reward your reason for acting, and do not settle into doing nothing either.',
    lesson: 'You decide what you save and spend this month, not what the market does next, so do your part well and let the rest go.',
  },

  // https://heritage.iitk.ac.in/gitasupersite/srimad?language=dv&field_chapter_value=2&field_nsutra_value=48
  {
    id: 'gita-2-48',
    source: 'Bhagavad Gita 2.48',
    sanskrit: 'योगस्थः कुरु कर्माणि सङ्गं त्यक्त्वा धनञ्जय ।\nसिद्ध्यसिद्ध्योः समो भूत्वा समत्वं योग उच्यते ॥',
    translation: 'Stay steady in your discipline and keep acting, letting go of clinging, and be the same in success and in failure. This evenness of mind is what is called yoga.',
    lesson: 'Handle a good month and a bad month the same way: keep the habit, look at the numbers, and do not let one result set your mood.',
  },

  // https://heritage.iitk.ac.in/gitasupersite/srimad?language=dv&field_chapter_value=2&field_nsutra_value=50
  {
    id: 'gita-2-50',
    source: 'Bhagavad Gita 2.50',
    sanskrit: 'बुद्धियुक्तो जहातीह उभे सुकृतदुष्कृते ।\nतस्माद्योगाय युज्यस्व योगः कर्मसु कौशलम् ॥',
    translation: 'A person united with steady wisdom lets go of both good and bad deeds here and now. So commit to this discipline, because it is skill in action.',
    lesson: 'Doing ordinary things well, like paying bills on time and checking where money went, is a skill, and skills improve with practice.',
  },

  // https://heritage.iitk.ac.in/gitasupersite/srimad?language=dv&field_chapter_value=2&field_nsutra_value=56
  {
    id: 'gita-2-56',
    source: 'Bhagavad Gita 2.56',
    sanskrit: 'दुःखेष्वनुद्विग्नमनाः सुखेषु विगतस्पृहः ।\nवीतरागभयक्रोधः स्थितधीर्मुनिरुच्यते ॥',
    translation: 'One who is not shaken by sorrow and does not crave pleasure, who is free of clinging, fear and anger, is called a sage of steady mind.',
    lesson: 'Big money decisions made in a panic or in a rush of excitement tend to go wrong, so let the feeling pass before you act.',
  },

  // Verses 2.62 and 2.63 are one thought, so they are one entry.
  // https://heritage.iitk.ac.in/gitasupersite/srimad?language=dv&field_chapter_value=2&field_nsutra_value=62
  // https://heritage.iitk.ac.in/gitasupersite/srimad?language=dv&field_chapter_value=2&field_nsutra_value=63
  {
    id: 'gita-2-62-63',
    source: 'Bhagavad Gita 2.62–63',
    sanskrit: 'ध्यायतो विषयान्पुंसः सङ्गस्तेषूपजायते ।\nसङ्गात् संजायते कामः कामात्क्रोधोऽभिजायते ॥\nक्रोधाद्भवति संमोहः संमोहात्स्मृतिविभ्रमः ।\nस्मृतिभ्रंशाद् बुद्धिनाशो बुद्धिनाशात्प्रणश्यति ॥',
    translation: 'Dwelling on what you want breeds attachment to it, attachment grows into craving, and craving turns to anger. Anger clouds the mind, a clouded mind loses its memory, and once memory and judgment are gone, a person is lost.',
    lesson: 'Spending often starts with just looking: the longer you linger on something you want, the harder it is to remember what you meant to do with your money.',
  },

  // https://heritage.iitk.ac.in/gitasupersite/srimad?language=dv&field_chapter_value=2&field_nsutra_value=70
  {
    id: 'gita-2-70',
    source: 'Bhagavad Gita 2.70',
    sanskrit: 'आपूर्यमाणमचलप्रतिष्ठं समुद्रमापः प्रविशन्ति यद्वत् ।\nतद्वत्कामा यं प्रविशन्ति सर्वे स शान्तिमाप्नोति न कामकामी ॥',
    translation: 'Waters flow into an ocean that is already full and does not move. In the same way, the person who lets every desire flow in and stays unmoved finds peace, and the one who chases desires does not.',
    lesson: 'You will keep feeling wants; the aim is to notice them without being carried off, so that a full life matters more than a full cart.',
  },

  // https://heritage.iitk.ac.in/gitasupersite/srimad?language=dv&field_chapter_value=3&field_nsutra_value=8
  {
    id: 'gita-3-8',
    source: 'Bhagavad Gita 3.8',
    sanskrit: 'नियतं कुरु कर्म त्वं कर्म ज्यायो ह्यकर्मणः ।\nशरीरयात्रापि च ते न प्रसिद्ध्येदकर्मणः ॥',
    translation: 'Do the work that is yours to do, because action is better than idleness. Even the upkeep of your own body would fail if you did nothing.',
    lesson: 'A plan you act on beats a perfect one you never start, and even a small transfer to savings this week counts.',
  },

  // https://heritage.iitk.ac.in/gitasupersite/srimad?language=dv&field_chapter_value=3&field_nsutra_value=21
  {
    id: 'gita-3-21',
    source: 'Bhagavad Gita 3.21',
    sanskrit: 'यद्यदाचरति श्रेष्ठस्तत्तदेवेतरो जनः ।\nस यत्प्रमाणं कुरुते लोकस्तदनुवर्तते ॥',
    translation: 'Whatever a respected person does, others copy, and whatever standard they set, the world follows.',
    lesson: 'People close to you, children most of all, learn about money from what you do far more than from what you say.',
  },

  // https://heritage.iitk.ac.in/gitasupersite/srimad?language=dv&field_chapter_value=3&field_nsutra_value=35
  {
    id: 'gita-3-35',
    source: 'Bhagavad Gita 3.35',
    sanskrit: 'श्रेयान्स्वधर्मो विगुणः परधर्मात्स्वनुष्ठितात् ।\nस्वधर्मे निधनं श्रेयः परधर्मो भयावहः ॥',
    translation: 'Your own duty, even done imperfectly, is better than someone else’s done well. It is better to fall following your own path, because another person’s path brings fear.',
    lesson: 'Measuring your finances against someone else’s is a poor guide, so build around your own goals, income and values.',
  },

  // https://heritage.iitk.ac.in/gitasupersite/srimad?language=dv&field_chapter_value=4&field_nsutra_value=22
  {
    id: 'gita-4-22',
    source: 'Bhagavad Gita 4.22',
    sanskrit: 'यदृच्छालाभसन्तुष्टो द्वन्द्वातीतो विमत्सरः ।\nसमः सिद्धावसिद्धौ च कृत्वापि न निबध्यते ॥',
    translation: 'Content with whatever comes on its own, past the pull of opposites, free of envy, and the same in success and failure, such a person acts and is not bound by it.',
    lesson: 'An income that goes up and down is easier to live with when your plan is built on the leaner months and the better ones are treated as a bonus.',
  },

  // https://heritage.iitk.ac.in/gitasupersite/srimad?language=dv&field_chapter_value=4&field_nsutra_value=38
  {
    id: 'gita-4-38',
    source: 'Bhagavad Gita 4.38',
    sanskrit: 'न हि ज्ञानेन सदृशं पवित्रमिह विद्यते ।\nतत्स्वयं योगसंसिद्धः कालेनात्मनि विन्दति ॥',
    translation: 'Nothing here cleanses like knowledge. A person who has been perfected through steady practice finds it within themselves, in time.',
    lesson: 'The knowledge this verse praises is knowledge of the self, but the patience it describes carries over: understanding money is not instant, and it grows with steady practice.',
  },

  // https://heritage.iitk.ac.in/gitasupersite/srimad?language=dv&field_chapter_value=4&field_nsutra_value=39
  {
    id: 'gita-4-39',
    source: 'Bhagavad Gita 4.39',
    sanskrit: 'श्रद्धावाँल्लभते ज्ञानं तत्परः संयतेन्द्रियः ।\nज्ञानं लब्ध्वा परां शान्तिमचिरेणाधिगच्छति ॥',
    translation: 'Someone with faith, who gives themselves to the task and keeps their senses in check, gains understanding. Having gained it, they soon come to deep peace.',
    lesson: 'Trust a plan enough to keep following it, and hold back impulse buys while you wait, because understanding and calm both come from steady practice.',
  },

  // https://heritage.iitk.ac.in/gitasupersite/srimad?language=dv&field_chapter_value=6&field_nsutra_value=5
  {
    id: 'gita-6-5',
    source: 'Bhagavad Gita 6.5',
    sanskrit: 'उद्धरेदात्मनाऽऽत्मानं नात्मानमवसादयेत् ।\nआत्मैव ह्यात्मनो बन्धुरात्मैव रिपुरात्मनः ॥',
    translation: 'Lift yourself up by your own effort and do not let yourself sink. You are your own friend, and you are also your own enemy.',
    lesson: 'Nobody else can build your money habits for you, and most of the help and most of the harm comes from your own choices.',
  },

  // https://heritage.iitk.ac.in/gitasupersite/srimad?language=dv&field_chapter_value=6&field_nsutra_value=16
  {
    id: 'gita-6-16',
    source: 'Bhagavad Gita 6.16',
    sanskrit: 'नात्यश्नतस्तु योगोऽस्ति न चैकान्तमनश्नतः ।\nन चातिस्वप्नशीलस्य जाग्रतो नैव चार्जुन ॥',
    translation: 'Yoga is not for one who eats too much, nor for one who does not eat at all, Arjuna, nor for one who sleeps too much, nor for one who keeps himself awake.',
    lesson: 'Cutting every small pleasure to save more tends to end in a splurge, so leave a little room in the budget for enjoying yourself.',
  },

  // https://heritage.iitk.ac.in/gitasupersite/srimad?language=dv&field_chapter_value=6&field_nsutra_value=17
  {
    id: 'gita-6-17',
    source: 'Bhagavad Gita 6.17',
    sanskrit: 'युक्ताहारविहारस्य युक्तचेष्टस्य कर्मसु ।\nयुक्तस्वप्नावबोधस्य योगो भवति दुःखहा ॥',
    translation: 'For someone who is moderate in eating and recreation, moderate in effort, and moderate in sleep and waking, discipline brings an end to sorrow.',
    lesson: 'A budget you can live with for years does more good than a strict one you drop after a month.',
  },

  // https://heritage.iitk.ac.in/gitasupersite/srimad?language=dv&field_chapter_value=16&field_nsutra_value=21
  {
    id: 'gita-16-21',
    source: 'Bhagavad Gita 16.21',
    sanskrit: 'त्रिविधं नरकस्येदं द्वारं नाशनमात्मनः ।\nकामः क्रोधस्तथा लोभस्तस्मादेतत्त्रयं त्यजेत् ॥',
    translation: 'There are three gates to hell, each destroying the self: desire, anger and greed. So a person should give these three up.',
    lesson: 'Wanting more, lashing out and hoarding all lead to poor money decisions, and noticing which one is at work is half the fix.',
  },

  // https://heritage.iitk.ac.in/gitasupersite/srimad?language=dv&field_chapter_value=17&field_nsutra_value=15
  {
    id: 'gita-17-15',
    source: 'Bhagavad Gita 17.15',
    sanskrit: 'अनुद्वेगकरं वाक्यं सत्यं प्रियहितं च यत् ।\nस्वाध्यायाभ्यसनं चैव वाङ्मयं तप उच्यते ॥',
    translation: 'Speech that does not upset anyone, that is true, kind and useful, together with the regular study of one’s texts, is called the discipline of speech.',
    lesson: 'Talk about money honestly and kindly, with your partner, your family and yourself, because a hard truth said gently is more useful than silence.',
  },

  // https://heritage.iitk.ac.in/gitasupersite/srimad?language=dv&field_chapter_value=17&field_nsutra_value=20
  {
    id: 'gita-17-20',
    source: 'Bhagavad Gita 17.20',
    sanskrit: 'दातव्यमिति यद्दानं दीयतेऽनुपकारिणे ।\nदेशे काले च पात्रे च तद्दानं सात्त्विकं स्मृतम् ॥',
    translation: 'A gift given simply because giving is right, to someone who cannot repay it, at a fitting place and time and to a worthy person, is called a pure gift.',
    lesson: 'Giving can be part of a healthy budget, and planning it ahead rather than on impulse makes it more thoughtful.',
  },

  // ---------------------------------------------------------------------------
  // Upanishads
  // ---------------------------------------------------------------------------

  // https://sa.wikisource.org/wiki/ईशावास्‍योपनिषद् (the page with the zero-width joiner in its title) and
  // https://sanskrit.today/shloka-misc-16/ . The usual printed form is used: "भुञ्जीथा मा" (the visarga drops before म).
  {
    id: 'isha-1',
    source: 'Isha Upanishad 1',
    sanskrit: 'ईशावास्यमिदं सर्वं यत्किञ्च जगत्यां जगत् ।\nतेन त्यक्तेन भुञ्जीथा मा गृधः कस्यस्विद्धनम् ॥',
    translation: 'All of this, everything that moves in the world, is pervaded by the divine. Enjoy it by letting go, and do not covet anyone else’s wealth.',
    lesson: 'Enjoy what you have without gripping it, because envy of other people’s money is a poor reason to spend your own.',
  },

  // https://sa.wikisource.org/wiki/कठोपनिषत्/प्रथमोध्यायः/द्वितीयवल्ली
  // That page breaks the first line apart ("मनुष्यमेतः तौ"). The usual joined form "मनुष्यमेतस्तौ" is used here,
  // as on https://stotram.lalitaalaalitah.com/2012/09/04/selections-from-kathopanishad/
  {
    id: 'katha-1-2-2',
    source: 'Katha Upanishad 1.2.2',
    sanskrit: 'श्रेयश्च प्रेयश्च मनुष्यमेतस्तौ\nसम्परीत्य विविनक्ति धीरः ।\nश्रेयो हि धीरोऽभिप्रेयसो वृणीते\nप्रेयो मन्दो योगक्षेमाद्वृणीते ॥',
    translation: 'The good and the merely pleasant both come to a person. The wise look closely at the two and tell them apart, choosing the good over the pleasant, while the dull choose the pleasant for the sake of getting and keeping.',
    lesson: 'Most money choices come down to what feels good now against what is good over time, and slowing down enough to tell them apart is the whole skill.',
  },

  // https://sa.wikisource.org/wiki/कठोपनिषत्/प्रथमोध्यायः/तृतीयवल्ली
  {
    id: 'katha-1-3-14',
    source: 'Katha Upanishad 1.3.14',
    sanskrit: 'उत्तिष्ठत जाग्रत\nप्राप्य वरान्निबोधत ।\nक्षुरस्य धारा निशिता दुरत्यया\nदुर्गं पथस्तत्कवयो वदन्ति ॥',
    translation: 'Arise and wake up. Seek out the best teachers and learn from them. The path is as hard to walk as the sharp edge of a razor, the wise say.',
    lesson: 'Starting is the hard part, so open the numbers even when it is uncomfortable and ask people who know more than you do.',
  },

  // https://sa.wikisource.org/wiki/तैत्तिरीयोपनिषदत्/शिक्षावल्ली (eleventh section)
  // Only this short run of the passage is quoted, so it ends with a single danda.
  {
    id: 'taittiriya-1-11-3',
    source: 'Taittiriya Upanishad 1.11.3',
    sanskrit: 'श्रद्धया देयम् । अश्रद्धयाऽदेयम् ।\nश्रिया देयम् । ह्रिया देयम् ।\nभिया देयम् । संविदा देयम् ।',
    translation: 'Give with faith, and do not give without it. Give generously, give with modesty, give with awe, and give with understanding.',
    lesson: 'How you give matters as much as how much, so give thoughtfully, within your means, and with care for the person receiving.',
  },

  // https://sa.wikisource.org/wiki/मुण्डकोपनिषद्
  {
    id: 'mundaka-3-1-6',
    source: 'Mundaka Upanishad 3.1.6',
    sanskrit: 'सत्यमेव जयते नानृतं\nसत्येन पन्था विततो देवयानः ।\nयेनाऽऽक्रमन्त्यृषयो ह्याप्तकामा\nयत्र तत् सत्यस्य परमं निधानम् ॥',
    translation: 'Truth alone prevails, not falsehood. By truth the way of the gods is laid out, and along it the sages whose wishes are fulfilled reach the highest home of truth.',
    lesson: 'Honest numbers beat comfortable ones, and looking squarely at where your money goes is where real progress starts.',
  },

  // https://sa.wikisource.org/wiki/बृहदारण्यक_उपनिषद्_1a
  // The page continues "...गमयेति" ("iti" closes the quotation), which is left off here.
  {
    id: 'brihadaranyaka-1-3-28',
    source: 'Brihadaranyaka Upanishad 1.3.28',
    sanskrit: 'असतो मा सद्गमय ।\nतमसो मा ज्योतिर्गमय ।\nमृत्योर्मामृतं गमय ॥',
    translation: 'Lead me from the unreal to the real, from darkness to light, and from death to deathlessness.',
    lesson: 'Seeing your money as it actually is, rather than as you hope it is, brings your decisions out of the dark.',
  },

  // ---------------------------------------------------------------------------
  // Vedas
  // ---------------------------------------------------------------------------

  // https://sa.wikisource.org/wiki/ऋग्वेदः_सूक्तं_१०.११७
  {
    id: 'rigveda-10-117-5',
    source: 'Rigveda 10.117.5',
    sanskrit: 'पृणीयादिन्नाधमानाय तव्यान्द्राघीयांसमनु पश्येत पन्थाम् ।\nओ हि वर्तन्ते रथ्येव चक्रान्यमन्यमुप तिष्ठन्त रायः ॥',
    translation: 'Let the person with plenty give to the one who asks, and look ahead along the longer road. Wealth turns like the wheels of a chariot, coming to one person and then to another.',
    lesson: 'Money moves on, so hold what you have with an open hand, because it came from other people and will pass to others.',
  },

  // https://sa.wikisource.org/wiki/ऋग्वेदः_सूक्तं_१.८९
  {
    id: 'rigveda-1-89-1',
    source: 'Rigveda 1.89.1',
    sanskrit: 'आ नो भद्राः क्रतवो यन्तु विश्वतोऽदब्धासो अपरीतास उद्भिदः ।\nदेवा नो यथा सदमिद्वृधे असन्नप्रायुवो रक्षितारो दिवेदिवे ॥',
    translation: 'May good thoughts reach us from every side, unhindered and unbroken, so that the gods are always there for our growth, tireless guardians, day after day.',
    lesson: 'Stay open to good ideas from anywhere, including from people who handle money differently from you, and keep whatever works.',
  },

  // https://sa.wikisource.org/wiki/ऐतरेय_ब्राह्मणम्/पञ्चिका_७_(सप्तम_पञ्चिका)
  // The page numbers this passage 7.15 and the lines are from the verse sung to Rohita. The passage is
  // prose around a verse, and only the verse is quoted.
  {
    id: 'aitareya-brahmana-7-15',
    source: 'Aitareya Brahmana 7.15',
    sanskrit: 'चरन्वै मधु विन्दति चरन्स्वादुमुदुम्बरम् ।\nसूर्यस्य पश्य श्रेमाणं यो न तन्द्रयते चरंश्चरैवेति ॥',
    translation: 'The one who keeps walking finds honey, and the one who keeps walking finds the sweet fig. Look at the sun, which never tires of moving. So keep walking.',
    lesson: 'Progress comes from steady motion, and small regular steps like a weekly check-in or a monthly deposit add up.',
  },

  // ---------------------------------------------------------------------------
  // Bhartrihari, Nitishataka
  // ---------------------------------------------------------------------------

  // https://sa.wikisource.org/wiki/नीतिशतकम् (verse 43 on that page; editions number it differently)
  {
    id: 'nitishataka-43',
    source: 'Bhartrihari, Nitishataka',
    sanskrit: 'दानं भोगो नाशस्तिस्रो गतयो भवन्ति वित्तस्य ।\nयो न ददाति न भुङ्क्ते तस्य तृतीया गतिर्भवति ॥',
    translation: 'Wealth has three possible fates: it is given, it is enjoyed, or it is lost. Whoever neither gives nor enjoys it meets the third.',
    lesson: 'Money that is never spent on what matters or shared is eventually lost to something anyway, so decide on purpose where yours goes.',
  },

  // https://sa.wikisource.org/wiki/नीतिशतकम् prints "कुर्वाणो" in the second line, but https://www.wisdomlib.org/sanskrit/quote/mss/subhashita-5297
  // and most editions read "कृत्वा यं", which is used here. It is a floating subhashita, so the credit to Bhartrihari varies by edition.
  {
    id: 'nitishataka-laziness',
    source: 'Subhashita, often credited to Bhartrihari’s Nitishataka',
    sanskrit: 'आलस्यं हि मनुष्याणां शरीरस्थो महान् रिपुः ।\nनास्त्युद्यमसमो बन्धुः कृत्वा यं नावसीदति ॥',
    translation: 'Laziness is the great enemy that lives inside a person’s own body. There is no friend like effort, for one who has put in the effort does not come to ruin.',
    lesson: 'Putting off the dull money jobs usually costs more than doing them, and steady effort is the most dependable friend you have.',
  },

  // ---------------------------------------------------------------------------
  // Hitopadesha (the numbers are those of the edition on the page; other editions differ)
  // ---------------------------------------------------------------------------

  // https://sa.wikisource.org/wiki/हितोपदेशः०१ (verse 6 on that page)
  // Wikisource prints the words apart ("पात्रत्वात् धनम्"). They are joined here, as the verse is normally printed.
  {
    id: 'hitopadesha-learning',
    source: 'Hitopadesha',
    sanskrit: 'विद्या ददाति विनयं विनयाद्याति पात्रताम् ।\nपात्रत्वाद्धनमाप्नोति धनाद्धर्मं ततः सुखम् ॥',
    translation: 'Learning gives humility, and humility brings a person to worthiness. From worthiness comes wealth, from wealth right action, and from that, happiness.',
    lesson: 'Learning comes first, and much of a steady, comfortable life tends to follow from it.',
  },

  // https://sa.wikisource.org/wiki/हितोपदेशः०१ (verse 3 on that page)
  {
    id: 'hitopadesha-save-and-learn',
    source: 'Hitopadesha',
    sanskrit: 'अजरामरवत् प्राज्ञो विद्यामर्थं च चिन्तयेत् ।\nगृहीत इव केशेषु मृत्युना धर्ममाचरेत् ॥',
    translation: 'A wise person should think about learning and about wealth as though they would never age or die, and should act rightly as though death already had them by the hair.',
    lesson: 'Save and learn as if you have all the time in the world, but do the right thing today, because you may not.',
  },

  // https://sa.wikisource.org/wiki/हितोपदेशः०१ (verse 36 on that page)
  {
    id: 'hitopadesha-effort',
    source: 'Hitopadesha',
    sanskrit: 'उद्यमेन हि सिध्यन्ति कार्याणि न मनोरथैः ।\nनहि सुप्तस्य सिंहस्य प्रविशन्ति मुखे मृगाः ॥',
    translation: 'Tasks are accomplished by effort, not by wishing. Deer do not wander into the mouth of a sleeping lion.',
    lesson: 'Wanting to save and actually setting up the transfer are different things, and only the second one changes your balance.',
  },

  // https://sa.wikisource.org/wiki/हितोपदेशः_०२,०३ (verse 71 on that page)
  {
    id: 'hitopadesha-one-family',
    source: 'Hitopadesha',
    sanskrit: 'अयं निजः परो वेति गणना लघुचेतसाम् ।\nउदारचरितानां तु वसुधैव कुटुम्बकम् ॥',
    translation: 'Counting “this one is ours and that one is a stranger” is how small minds think. For those of generous character, the whole world is family.',
    lesson: 'Generosity comes easier when you stop sorting people into those who count and those who do not.',
  },

  // https://sa.wikisource.org/wiki/हितोपदेशः_४ (verse 137 on that page)
  // The same verse is also given in the Chanakya Niti and the Panchatantra, with small differences in wording.
  {
    id: 'hitopadesha-contentment',
    source: 'Hitopadesha',
    sanskrit: 'सन्तोषामृततृप्तानां यत्सुखं शान्तचेतसाम् ।\nकुतस्तद्धनलुब्धानामितश्चेतश्च धावताम् ॥',
    translation: 'The happiness of calm people, content on the nectar of contentment, is not something that greedy people running this way and that can ever have.',
    lesson: 'Enough is a number you get to choose, and contentment is worth more than a bigger income chased without end.',
  },

  // ---------------------------------------------------------------------------
  // Chanakya Niti
  // ---------------------------------------------------------------------------

  // https://sa.wikisource.org/wiki/चाणक्यनीतिः (chapter 12 on that page; editions number the chapters differently)
  // That page prints "स हेतु" without the visarga; "स हेतुः" is the reading in the Hitopadesha (https://sa.wikisource.org/wiki/हितोपदेशः_०७) and elsewhere, so it is used here.
  {
    id: 'chanakya-drop-by-drop',
    source: 'Chanakya Niti (also in the Hitopadesha)',
    sanskrit: 'जलबिन्दुनिपातेन क्रमशः पूर्यते घटः ।\nस हेतुः सर्वविद्यानां धर्मस्य च धनस्य च ॥',
    translation: 'A pot fills one drop at a time. The same holds for every kind of learning, for goodness, and for wealth.',
    lesson: 'Small amounts set aside regularly beat the occasional big effort, so a modest habit you keep is worth more than a bold plan you drop.',
  },

  // https://www.siva.sh/chanakya-neeti/13/7 (numbered 13.7 there; other pages quote the same text). A Mahabharata
  // and Panchatantra version of the saying ends "दीर्घसूत्री विनश्यति" instead; this is the Chanakya Niti reading.
  {
    id: 'chanakya-plan-ahead',
    source: 'Chanakya Niti, traditionally credited',
    sanskrit: 'अनागतविधाता च प्रत्युत्पन्नमतिस्तथा ।\nद्वावेतौ सुखमेधेते यद्भविष्यो विनश्यति ॥',
    translation: 'Two kinds of people do well: the one who prepares for what has not happened yet, and the one who thinks clearly when trouble arrives. The one who shrugs and says “whatever will be, will be” comes to ruin.',
    lesson: 'An emergency fund set up before you need it, and a calm look at the numbers when a surprise bill lands, do more than hoping it all works out.',
  },

  // https://www.siva.sh/chanakya-neeti/16/20 (numbered 16.20 there; other pages quote the same text).
  {
    id: 'chanakya-within-reach',
    source: 'Chanakya Niti, traditionally credited',
    sanskrit: 'पुस्तकस्था तु या विद्या परहस्तगतं धनम् ।\nकार्यकाले समुत्पन्ने न सा विद्या न तद्धनम् ॥',
    translation: 'Knowledge that stays in a book and money that sits in someone else’s hands are no help when the moment comes to use them. Then it is neither knowledge nor wealth.',
    lesson: 'Money that is lent out or locked away cannot pay for an emergency, so keep some of it where you can reach it the same day.',
  },

  // ---------------------------------------------------------------------------
  // Mahabharata and Manusmriti
  // ---------------------------------------------------------------------------

  // https://sa.wikisource.org/wiki/महाभारतम्-05-उद्योगपर्व-036 (numbered 5.36.30 on that page; Vidura’s counsel)
  {
    id: 'mahabharata-guard-character',
    source: 'Mahabharata, Udyoga Parva',
    sanskrit: 'वृत्तं यत्नेन संरक्षेद्वित्तमेति च याति च ।\nअक्षीणो वित्ततः क्षीणो वृत्ततस्तु हतो हतः ॥',
    translation: 'Guard your character with care, because wealth comes and goes. Someone who has lost wealth has lost little, but someone who has lost character is truly destroyed.',
    lesson: 'Money can be earned back, but a name for being honest is much harder to rebuild.',
  },

  // https://sa.wikisource.org/wiki/महाभारतम्-05-उद्योगपर्व-033 (numbered 5.33.85 on that page; Vidura’s counsel)
  // This edition reads "तन्द्री" where some others read "तन्द्रा"; the meaning is the same.
  {
    id: 'mahabharata-six-faults',
    source: 'Mahabharata, Udyoga Parva',
    sanskrit: 'षड्दोषाः पुरुषेणेह हातव्या भूतिमिच्छता ।\nनिद्रा तन्द्री भयं क्रोध आलस्यं दीर्घसूत्रता ॥',
    translation: 'A person who wants to prosper should give up six faults: too much sleep, drowsiness, fear, anger, laziness and putting things off.',
    lesson: 'Putting things off is on the list for a reason, and the bill, the review and the savings plan are all easier to handle now.',
  },

  // https://enjoylearningsanskrit.com/scriptures/manu-smriti/chapter-2/verse-94
  // The same couplet is found in the Mahabharata (Adi Parva), but the page used for the text is Manusmriti 2.94.
  // Text checked against https://sa.wikisource.org/wiki/मनुस्मृतिः/द्वितीयोध्यायः, which reads कृष्णवर्त्मेव ("like a fire").
  {
    id: 'manusmriti-2-94',
    source: 'Manusmriti 2.94, also in the Mahabharata',
    sanskrit: 'न जातु कामः कामानामुपभोगेन शाम्यति ।\nहविषा कृष्णवर्त्मेव भूय एवाभिवर्धते ॥',
    translation: 'Desire is never put to rest by feeding it. Like a fire given clarified butter, it only flares up again.',
    lesson: 'Buying something to feel satisfied tends to raise the bar for next time, and a longer pause between wanting and buying helps.',
  },

  // ---------------------------------------------------------------------------
  // Yoga Sutras
  // ---------------------------------------------------------------------------

  // https://sa.wikisource.org/wiki/योगसूत्रम्/पादः_२
  {
    id: 'yoga-sutra-2-42',
    source: 'Yoga Sutras 2.42',
    sanskrit: 'संतोषादनुत्तमः सुखलाभः ॥',
    translation: 'From contentment comes happiness beyond compare.',
    lesson: 'Wanting a little less than you could afford is one of the cheapest ways to be happier.',
  },
];
