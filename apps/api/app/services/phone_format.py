"""Phone numbers as the rest of the world writes them.

Numbers are stored as digits, the way WhatsApp reports them. In two countries
that is not the number itself: WhatsApp kept the form its accounts were opened
with after the numbering plan changed. Another system rejects those, or files
the same person twice.
"""

import re

import phonenumbers

_MEXICO = re.compile(r"52(1?)(\d{10})")
_BRAZIL_MOBILE = re.compile(r"55(\d{2})(9?)([6-9]\d{7})")


def other_form(digits: str) -> str | None:
    """The same number in its other written form, for the countries that have
    two. Mexico dropped the 1 before its mobiles and WhatsApp still writes it;
    Brazil added a 9 to its mobiles and older WhatsApp accounts lack it."""
    if match := _MEXICO.fullmatch(digits):
        return f"52{match[2]}" if match[1] else f"521{match[2]}"
    if match := _BRAZIL_MOBILE.fullmatch(digits):
        area, nine, number = match.groups()
        return f"55{area}{number}" if nine else f"55{area}9{number}"
    return None


def e164(digits: str) -> str | None:
    """``+`` and the complete number, or None when it is not one: a national
    number somebody typed without its country code."""
    for form in (digits, other_form(digits)):
        if form is None:
            continue
        try:
            number = phonenumbers.parse(f"+{form}", None)
        except phonenumbers.NumberParseException:
            continue
        if phonenumbers.is_valid_number(number):
            return phonenumbers.format_number(number, phonenumbers.PhoneNumberFormat.E164)
    return None
