# User guide

[English](#english) · [हिन्दी](#हिन्दी)

Words in **bold** are the words you see on the screen.

## English

The app works without internet. All data stays on this phone. The tabs at the bottom are **Home**, **Inventory**, **Scan**, **QR Maker**, **Reports** and **Settings**.
To change the language, open **Settings** and use **Language**.

### Add an item

1. In **Inventory**, tap the + sign at the top. On first use, tap **Add item** on the **Home** page.
2. Type the **Item name** and **Category**, and choose the **Unit**: kg, L (litre), Nos (number) or another. The unit cannot be changed after the first stock entry.
3. Type the **Quantity** you have now, **Received on** and **Expiry date**. If you have no stock yet, leave the quantity empty.
4. For a low stock warning, fill in **Alert when stock falls to**. Write anything else in **Remarks**.
5. If the item comes in packets or boxes, tap **More details**. Fill in **In one packet** or **In one box** and tick **I have checked these sizes**. You can then receive and issue in that unit.
6. Tap **Save**. The item and its first stock are saved together.

### Receive stock

1. Tap **Receive** on the **Home** page and choose the item. You can also open the item and tap **Receive**.
2. Type the **Quantity** and choose the **Unit**, **Location** and **Expiry date**. If you do not know the expiry date, leave it as **Unknown**.
3. For the batch, supplier or packet IDs, tap **More details**. Packet IDs appear only when the unit is Packet.
4. Tap **Save**. Read **Check before saving**, then tap **Confirm**.

### Issue stock

1. Tap **Issue** on the **Home** page and choose the item. You can also open the item and tap **Issue**.
2. Type the **Quantity**. The stock that expires first is used first. **Taken from** shows the batch and location.
3. To take another batch or location, tap **More details** and choose it under **From**. The bill or slip number and the reason are there too.
4. Tap **Issue**, check, then tap **Confirm**.

Expired, damaged and quarantined stock cannot be issued.

### Move, return and correct

- Move: open the item, tap **Transfer**, type the quantity, choose **To** and confirm.
- Return: open the item, tap **More**, then **History**. Open the issue entry and tap **Return**. You can note the reason and who returned it. Returned stock is kept aside. To use it again, tap **More**, then **Release**.
- Damaged or bad stock: open the item, tap **More**, then **Quarantine**, **Mark damaged** or **Remove from stock**.
- Wrong entry: open it in **History**, tap **Undo entry** and write a reason. Both entries stay in the history.
- Wrong batch or date: open the item and tap **Edit batch details**. The app warns you if the same batch was received with other dates.

### Count stock

1. Open **Settings**, then **Stock count**. Choose the **Location** and tap **Start count**.
2. Type what you counted for each line, or tap **Scan to count**. A packet label is counted by itself. For other labels, type the quantity.
3. Type 0 if there is none. A line that you leave empty is **Not counted** and will not change.
4. Tap **Finish count**, then **Confirm**. The app corrects the stock to your count.

Found stock that is not in the list? Tap **Add found stock**, choose the item and the delivery, then type the quantity. If the app says it is recorded at another location, use **Transfer** instead.

If stock moved during the count, the app shows new numbers. Check them and tap **Finish count** again.

### Scan a label

1. Open **Scan**, allow the camera and hold the code inside the frame. You can also use **Torch on**, **From gallery** or **Find by name**.
2. For a label from this phone, you see the stock now. **Issue** and **Transfer** then use only the stock of that label. To see what was printed, turn on **Show what the label says**.
3. For a label from another phone, you see only the printed values. That phone's stock now is not known. If you have the same item, tap **Receive into this item**. If not, tap **Add as a new item**. Count the stock and type the quantity yourself.

Scanning never changes stock.

### Make and print labels

1. Open **QR Maker** and choose one:
   - **Enter manually**: a label only. Nothing is added to stock.
   - **Choose from inventory**: a label for an item, batch, delivery, location or packet. You can also open an item, tap **More**, then **Print label**.
   - **Labels for many items**: tick the items, then tap the button at the bottom.
2. For each field, tick **Print** to show it on the label and **In QR** to put it in the code. Anyone who scans the code can read that text. In **Quantity**, type only a number.
3. Choose the **Label size**. For a roll printer, choose **58 mm roll: 48 × 60 mm** or **80 mm roll: 72 × 50 mm**. For other printers, choose the **Paper**: A4, A3, A5, A6, Letter, Legal, 4 × 6 in, **Custom size** or **Thermal roll (one per page)**. For a sideways page, turn on **Landscape page**.
4. Type the **Copies**. For many equal labels on one page, tap **Fill the page**. If some labels on a sheet are already used, tap **More details** and set **Start at position**. Margins, **Text size** and **Add logo** are there too.
5. Look at **Preview**. If the app says the code is too small, use a bigger label or fewer fields. The buttons work only when every label is correct. With many labels, you see the first one, and the app names any label that cannot be printed. Correct it, or tap **Leave these labels out**.
6. Tap **Print one test label** and scan the printed label.
7. Then tap **Print**, **Save PDF**, **Save PNG**, **Share** or **Bluetooth printer**. A PNG holds one label. A PDF holds all pages.

In the print window, choose the same paper size and 100% scale. Bluetooth printers have not been tested with real printers.
To use the same layout again, tap **Save this label for later**.

### Reports

1. Open **Reports** and choose a report, for example **Current stock** or **Stock issued**.
2. Tap **Filters** to choose dates, item, category, batch or location. Date filters are only in reports of entries.
3. Tap **PDF** or **Excel**, then choose to save or to share the file.

### Import from Excel

1. In **Settings**, tap **Save blank Excel template**. Fill in the sheets "Items" and "Opening Stock" on a computer. Dates are written like 2026-12-31. Do not use formulas.
2. Tap **Import from Excel**, then **Choose an Excel file**.
3. Check the numbers. If there are problems, correct the file and choose it again. A warning about other dates for a batch does not stop the import.
4. Tap **Import**. If any row has a problem, nothing is imported. Importing the same file again does not add the same stock twice.

Items that already exist are left as they are. The import does not update them.

### Reminders

In **Settings**, turn on **Daily reminders** and allow notifications. Choose the days under **Remind before expiry**. The phone checks about once a day, so a reminder can come late. The **Home** page always shows low, expiring and expired stock.

### Backup and restore

**The backup file is not locked (not encrypted). Anyone who has it can read your stock.** Keep it in a safe place.

1. In **Settings**, tap **Back up everything** and choose where to save the file. Do this often. Keep a copy outside the phone, because a lost phone means lost data.
2. To bring it back, tap **Restore a backup** and choose the file. Check the numbers and tap **Replace**. This replaces everything now in the app. The app then starts again.
3. If the restore fails, your earlier data stays.

Uninstalling the app deletes all its data. Make a backup first.

## हिन्दी

**मोटे** अक्षरों वाले शब्द स्क्रीन पर दिखते हैं।

यह ऐप बिना इंटरनेट के चलता है। सारा डेटा इसी फ़ोन में रहता है। नीचे के टैब हैं: **होम**, **स्टॉक**, **स्कैन**, **QR बनाएँ**, **रिपोर्ट** और **सेटिंग**।
भाषा बदलने के लिए **सेटिंग** खोलें और **भाषा** चुनें।

### वस्तु जोड़ें

1. **स्टॉक** में ऊपर + चिह्न दबाएँ। पहली बार **होम** पर **वस्तु जोड़ें** दबाएँ।
2. **वस्तु का नाम** लिखें और **इकाई** चुनें। पहली स्टॉक प्रविष्टि के बाद इकाई नहीं बदल सकती।
3. कम माल की चेतावनी चाहिए तो **और विवरण** दबाएँ और **इतना बचे तो बताएँ** में मात्रा लिखें।
4. वस्तु पैकेट में आती है तो **और विवरण** दबाएँ। **एक पैकेट में** की मात्रा लिखें और **मैंने यह पैकेट मात्रा जाँच ली है** पर निशान लगाएँ।
5. तुरंत माल जोड़ना हो तो **सहेजें और माल जोड़ें** दबाएँ, नहीं तो **केवल सहेजें**।

### माल प्राप्त करें

1. **होम** पर **प्राप्त करें** दबाएँ और वस्तु चुनें। वस्तु खोलकर भी **प्राप्त करें** दबा सकते हैं।
2. **मात्रा** लिखें। **इकाई**, **स्थान** और **समाप्ति तिथि** चुनें। समाप्ति तिथि पता न हो तो **अज्ञात** रहने दें।
3. बैच, सप्लायर या पैकेट ID लिखने के लिए **और विवरण** दबाएँ। पैकेट ID तभी दिखती है जब इकाई Packet हो।
4. **सहेजें** दबाएँ। **सहेजने से पहले जाँचें** पढ़ें, फिर **पुष्टि करें** दबाएँ।

### माल जारी करें

1. **होम** पर **जारी करें** दबाएँ और वस्तु चुनें। वस्तु खोलकर भी **जारी करें** दबा सकते हैं।
2. **मात्रा** लिखें। जिस माल की अवधि पहले समाप्त होती है, वह पहले जाता है। **यहाँ से लिया जाएगा** में बैच और स्थान दिखता है।
3. दूसरा बैच या स्थान चुनने के लिए **और विवरण** दबाएँ और **कहाँ से** में चुनें। बिल या पर्ची नंबर और कारण भी वहीं हैं।
4. **जारी करें** दबाएँ, जाँचें, फिर **पुष्टि करें** दबाएँ।

अवधि समाप्त, खराब और अलग रखा माल जारी नहीं होता।

### स्थान बदलें, वापस लें और सुधारें

- दूसरे स्थान पर भेजें: वस्तु खोलें, **स्थानांतरण** दबाएँ, मात्रा लिखें, **कहाँ** चुनें और पुष्टि करें।
- वापसी: वस्तु खोलें, **और** दबाएँ, फिर **इतिहास**। जारी की प्रविष्टि खोलें और **वापसी** दबाएँ। वापस आया माल अलग रखा जाता है। फिर उपयोग के लिए **और** दबाएँ, फिर **मुक्त करें**।
- खराब माल: वस्तु खोलें, **और** दबाएँ, फिर **अलग रखें**, **खराब दर्ज करें** या **स्टॉक से हटाएँ**।
- गलत प्रविष्टि: उसे **इतिहास** में खोलें, **प्रविष्टि पलटें** दबाएँ और कारण लिखें। दोनों प्रविष्टियाँ इतिहास में रहती हैं।
- गलत बैच या तिथि: वस्तु खोलें और **बैच विवरण बदलें** दबाएँ। वही बैच पहले दूसरी तिथियों के साथ आया हो तो ऐप बताता है।

### स्टॉक गिनें

1. **सेटिंग** खोलें, फिर **स्टॉक गिनती**। **स्थान** चुनें और **गिनती शुरू करें** दबाएँ।
2. हर पंक्ति में गिनी हुई मात्रा लिखें, या **स्कैन करके गिनें** दबाएँ। पैकेट का लेबल अपने आप गिना जाता है। दूसरे लेबल में मात्रा लिखें।
3. माल न हो तो 0 लिखें। खाली पंक्ति **नहीं गिना** मानी जाती है और नहीं बदलती।
4. **गिनती पूरी करें** दबाएँ, फिर **पुष्टि करें**। ऐप स्टॉक को आपकी गिनती के बराबर कर देता है।

गिनती के बीच माल बदला हो तो ऐप नई संख्याएँ दिखाता है। उन्हें जाँचें और फिर **गिनती पूरी करें** दबाएँ।

### लेबल स्कैन करें

1. **स्कैन** खोलें, कैमरा अनुमति दें और कोड को चौखट के अंदर रखें। **टॉर्च जलाएँ**, **गैलरी से** और **नाम से खोजें** भी हैं।
2. इसी फ़ोन का लेबल हो तो अभी का स्टॉक दिखता है। तब **जारी करें** और **स्थानांतरण** केवल उसी लेबल का माल लेते हैं। छपी जानकारी देखने के लिए **लेबल पर छपी जानकारी दिखाएँ** चालू करें।
3. दूसरे फ़ोन का लेबल हो तो केवल छपी जानकारी दिखती है। उस फ़ोन का अभी का स्टॉक पता नहीं चलता। वही वस्तु आपके पास हो तो **इस वस्तु में प्राप्त करें** दबाएँ, नहीं तो **नई वस्तु के रूप में जोड़ें**। माल गिनकर मात्रा खुद लिखें।

स्कैन करने से स्टॉक कभी नहीं बदलता।

### लेबल बनाएँ और छापें

1. **QR बनाएँ** खोलें और एक चुनें:
   - **खुद भरें**: केवल लेबल। स्टॉक में कुछ नहीं जुड़ता।
   - **स्टॉक से चुनें**: वस्तु, बैच, एक बार आए माल, स्थान या पैकेट का लेबल। वस्तु खोलकर **और** दबाएँ, फिर **लेबल छापें**, तब भी यही खुलता है।
   - **कई वस्तुओं के लेबल**: वस्तुओं पर निशान लगाएँ, फिर नीचे का बटन दबाएँ।
2. हर फ़ील्ड में **छापें** पर निशान हो तो वह लेबल पर छपता है, और **QR में** पर निशान हो तो कोड में जाता है। कोड का पाठ कोई भी पढ़ सकता है। **मात्रा** में केवल संख्या लिखें।
3. **लेबल आकार** चुनें। रोल प्रिंटर के लिए **58 mm रोल: 48 × 60 mm** या **80 mm रोल: 72 × 50 mm** चुनें। दूसरे प्रिंटर के लिए **कागज़** चुनें: A4, A3, A5, A6, Letter, Legal, 4 × 6 in, **अपना आकार** या **थर्मल रोल (हर पेज पर एक)**। आड़े पेज के लिए **आड़ा पेज** चालू करें।
4. **प्रतियाँ** लिखें। एक पेज पर एक जैसे कई लेबल के लिए **पूरा पेज भरें** दबाएँ। शीट के कुछ लेबल पहले उपयोग हो चुके हों तो **और विवरण** दबाएँ और **इस स्थान से शुरू** भरें। हाशिया, **अक्षर आकार** और **लोगो जोड़ें** भी वहीं हैं।
5. **पूर्वावलोकन** देखें। ऐप कहे कि कोड बहुत छोटा है, तो बड़ा लेबल लें या फ़ील्ड कम करें। हर लेबल सही होने पर ही बटन काम करते हैं। कई लेबल हों तो पहला दिखता है, और जो लेबल नहीं छप सकता उसका नाम ऐप बताता है। उसे ठीक करें या **इन लेबल को हटाएँ** दबाएँ।
6. **एक जाँच लेबल प्रिंट करें** दबाएँ और छपे लेबल को स्कैन करके देखें।
7. फिर **प्रिंट**, **PDF सहेजें**, **PNG सहेजें**, **साझा करें** या **ब्लूटूथ प्रिंटर** दबाएँ। PNG में एक लेबल होता है। PDF में सभी पेज होते हैं।

प्रिंट विंडो में वही कागज़ और 100% आकार चुनें। ब्लूटूथ प्रिंटर की असली प्रिंटर पर जाँच नहीं हुई है।
यही लेबल फिर बनाने के लिए **यह लेबल बाद के लिए सहेजें** दबाएँ।

### रिपोर्ट

1. **रिपोर्ट** खोलें और एक रिपोर्ट चुनें, जैसे **वर्तमान स्टॉक** या **जारी माल**।
2. तारीख, वस्तु, श्रेणी, बैच या स्थान चुनने के लिए **फ़िल्टर** दबाएँ। तारीख केवल प्रविष्टियों वाली रिपोर्ट में होती है।
3. **PDF** या **Excel** दबाएँ, फिर फ़ाइल सहेजना या साझा करना चुनें।

### Excel से आयात

1. **सेटिंग** में **खाली Excel टेम्पलेट सहेजें** दबाएँ। कंप्यूटर पर "Items" और "Opening Stock" शीट भरें। तारीख 2026-12-31 जैसे लिखें। फ़ॉर्मूले न लिखें।
2. **Excel से आयात** दबाएँ, फिर **Excel फ़ाइल चुनें**।
3. संख्याएँ जाँचें। गड़बड़ी दिखे तो फ़ाइल ठीक करें और फिर चुनें। बैच की दूसरी तिथियों की चेतावनी से आयात नहीं रुकता।
4. **आयात करें** दबाएँ। एक भी पंक्ति में गड़बड़ी हो तो कुछ आयात नहीं होता। वही फ़ाइल दोबारा आयात करने पर वही माल दो बार नहीं जुड़ता।

जो वस्तुएँ पहले से हैं, वे वैसी ही रहती हैं। आयात उन्हें नहीं बदलता।

### याद दिलाना

**सेटिंग** में **रोज़ याद दिलाएँ** चालू करें और सूचनाओं की अनुमति दें। **समाप्ति से पहले याद दिलाएँ** में दिन चुनें। फ़ोन लगभग दिन में एक बार जाँचता है, इसलिए सूचना देर से आ सकती है। **होम** पर कम, जल्दी समाप्त होने वाला और अवधि समाप्त माल हमेशा दिखता है।

### बैकअप और वापस लाना

**बैकअप फ़ाइल पर ताला नहीं है (एन्क्रिप्टेड नहीं)। जिसके पास होगी, वह आपका स्टॉक पढ़ सकता है।** इसे सुरक्षित जगह रखें।

1. **सेटिंग** में **सब कुछ बैकअप करें** दबाएँ और फ़ाइल की जगह चुनें। यह अक्सर करें। एक प्रति फ़ोन के बाहर रखें, क्योंकि फ़ोन खोने पर डेटा भी खो जाता है।
2. वापस लाने के लिए **बैकअप से वापस लाएँ** दबाएँ और फ़ाइल चुनें। संख्याएँ जाँचें और **बदलें** दबाएँ। इससे ऐप का सारा मौजूदा डेटा बदल जाता है। फिर ऐप दोबारा शुरू होता है।
3. वापस लाना सफल न हो तो आपका पहले का डेटा वैसा ही रहता है।

ऐप हटाने पर उसका सारा डेटा मिट जाता है। पहले बैकअप बनाएँ।
